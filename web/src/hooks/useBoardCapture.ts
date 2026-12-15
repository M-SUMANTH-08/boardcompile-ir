"use client";

import {
  useCallback,
  useEffect,
  useRef,
  useState,
  useSyncExternalStore,
} from "react";
import {
  autoCropBoard,
  type CropRegionNorm,
} from "@/lib/vision/autoCropBoard";

interface SpeechRecognitionAlternativeLike {
  transcript: string;
  confidence: number;
}

interface SpeechRecognitionResultLike {
  isFinal: boolean;
  length: number;
  [index: number]: SpeechRecognitionAlternativeLike;
}

interface SpeechRecognitionResultListLike {
  length: number;
  [index: number]: SpeechRecognitionResultLike;
}

interface SpeechRecognitionEventLike {
  resultIndex: number;
  results: SpeechRecognitionResultListLike;
}

interface SpeechRecognitionErrorEventLike {
  error: string;
  message?: string;
}

interface SpeechRecognitionInstanceLike {
  continuous: boolean;
  interimResults: boolean;
  lang: string;
  onresult: ((event: SpeechRecognitionEventLike) => void) | null;
  onerror: ((event: SpeechRecognitionErrorEventLike) => void) | null;
  onend: (() => void) | null;
  start: () => void;
  stop: () => void;
  abort: () => void;
}

type SpeechRecognitionConstructorLike = new () => SpeechRecognitionInstanceLike;

interface WindowWithSpeech extends Window {
  SpeechRecognition?: SpeechRecognitionConstructorLike;
  webkitSpeechRecognition?: SpeechRecognitionConstructorLike;
}

interface ZoomCapabilityRange {
  min?: number;
  max?: number;
  step?: number;
}

interface ExtendedTrackCapabilities extends MediaTrackCapabilities {
  zoom?: ZoomCapabilityRange;
}

export type CameraZoomLevel = 1 | 3;

export interface CapturedBoardPhoto {
  dataUrl: string;
  width: number;
  height: number;
  originalImageUrl: string;
  croppedImageUrl: string;
  croppedWidth: number;
  croppedHeight: number;
  cropRegion: CropRegionNorm;
  trimmedPercent: number;
  autoCropMs: number;
  source: "camera" | "upload";
}

export interface UseBoardCaptureResult {
  videoRef: React.RefObject<HTMLVideoElement | null>;
  isCameraSupported: boolean;
  isCameraActive: boolean;
  isStartingCamera: boolean;
  cameraError: string | null;
  zoomLevel: CameraZoomLevel;
  nativeZoomSupported: boolean;
  capturedPhoto: CapturedBoardPhoto | null;
  isSpeechSupported: boolean;
  isListening: boolean;
  transcript: string;
  interimTranscript: string;
  speechError: string | null;
  startCamera: () => Promise<void>;
  stopCamera: () => void;
  setZoomLevel: (zoom: CameraZoomLevel) => Promise<void>;
  capturePhoto: () => Promise<CapturedBoardPhoto | null>;
  uploadImageFile: (file: File) => Promise<CapturedBoardPhoto>;
  clearCapturedPhoto: () => void;
  startListening: () => void;
  stopListening: () => void;
  setTranscript: (value: string) => void;
  clearTranscript: () => void;
}

const MAX_UPLOAD_DIMENSION = 1280;

function readFileAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === "string") {
        resolve(reader.result);
      } else {
        reject(new Error("Could not read image file."));
      }
    };
    reader.onerror = () => reject(new Error("Failed to read uploaded file."));
    reader.readAsDataURL(file);
  });
}

function decodeImage(dataUrl: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () => reject(new Error("Uploaded file is not a valid image."));
    img.src = dataUrl;
  });
}

function getSpeechConstructor(): SpeechRecognitionConstructorLike | null {
  if (typeof window === "undefined") {
    return null;
  }
  const win = window as WindowWithSpeech;
  return win.SpeechRecognition ?? win.webkitSpeechRecognition ?? null;
}

function subscribeNoop(): () => void {
  return () => {};
}

function getCameraSupportSnapshot(): boolean {
  return (
    typeof navigator !== "undefined" &&
    Boolean(navigator.mediaDevices?.getUserMedia)
  );
}

function getSpeechSupportSnapshot(): boolean {
  return getSpeechConstructor() !== null;
}

function getServerSupportSnapshot(): boolean {
  return false;
}

/**
 * Provides real rear-camera streaming (`getUserMedia`), 1x / 3x telephoto zoom
 * with crop fallback, image file upload, and live Web Speech API voice capture
 * backed by an editable transcript.
 */
export function useBoardCapture(): UseBoardCaptureResult {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const recognitionRef = useRef<SpeechRecognitionInstanceLike | null>(null);
  const baseTranscriptRef = useRef<string>("");
  const finalSpeechRef = useRef<string>("");

  const isCameraSupported = useSyncExternalStore(
    subscribeNoop,
    getCameraSupportSnapshot,
    getServerSupportSnapshot,
  );
  const isSpeechSupported = useSyncExternalStore(
    subscribeNoop,
    getSpeechSupportSnapshot,
    getServerSupportSnapshot,
  );

  const [isCameraActive, setIsCameraActive] = useState(false);
  const [isStartingCamera, setIsStartingCamera] = useState(false);
  const [cameraError, setCameraError] = useState<string | null>(null);
  const [zoomLevel, setZoomState] = useState<CameraZoomLevel>(1);
  const [nativeZoomSupported, setNativeZoomSupported] = useState(false);
  const [capturedPhoto, setCapturedPhoto] = useState<CapturedBoardPhoto | null>(
    null,
  );

  const [isListening, setIsListening] = useState(false);
  const [transcript, setTranscriptState] = useState("");
  const [interimTranscript, setInterimTranscript] = useState("");
  const [speechError, setSpeechError] = useState<string | null>(null);

  const stopCamera = useCallback(() => {
    const stream = streamRef.current;
    if (stream) {
      for (const track of stream.getTracks()) {
        track.stop();
      }
      streamRef.current = null;
    }
    if (videoRef.current) {
      videoRef.current.srcObject = null;
    }
    setIsCameraActive(false);
    setNativeZoomSupported(false);
  }, []);

  const stopListening = useCallback(() => {
    const recognition = recognitionRef.current;
    if (recognition) {
      try {
        recognition.stop();
      } catch {
        // Ignore stop errors if recognition already ended.
      }
    }
    setIsListening(false);
    setInterimTranscript("");
  }, []);

  useEffect(() => {
    const videoEl = videoRef.current;
    const stream = streamRef.current;
    if (isCameraActive && videoEl && stream && videoEl.srcObject !== stream) {
      videoEl.srcObject = stream;
      void videoEl.play().catch(() => {
        // Ignore autoplay interruption when switching streams.
      });
    }
  }, [isCameraActive]);

  useEffect(() => {
    return () => {
      stopCamera();
      const recognition = recognitionRef.current;
      if (recognition) {
        try {
          recognition.abort();
        } catch {
          // Ignore cleanup errors.
        }
        recognitionRef.current = null;
      }
    };
  }, [stopCamera]);

  const applyNativeZoomIfSupported = useCallback(
    async (
      track: MediaStreamTrack | undefined,
      targetZoom: CameraZoomLevel,
    ): Promise<boolean> => {
      if (!track || typeof track.getCapabilities !== "function") {
        setNativeZoomSupported(false);
        return false;
      }

      const capabilities = track.getCapabilities() as ExtendedTrackCapabilities;
      const zoomRange = capabilities.zoom;
      if (
        !zoomRange ||
        typeof zoomRange.min !== "number" ||
        typeof zoomRange.max !== "number" ||
        zoomRange.max < 1.5
      ) {
        setNativeZoomSupported(false);
        return false;
      }

      setNativeZoomSupported(true);
      const clampedZoom = Math.min(
        zoomRange.max,
        Math.max(zoomRange.min, targetZoom),
      );
      try {
        await track.applyConstraints({
          advanced: [{ zoom: clampedZoom } as MediaTrackConstraintSet],
        });
        return true;
      } catch {
        return false;
      }
    },
    [],
  );

  const startCamera = useCallback(async () => {
    if (
      typeof navigator === "undefined" ||
      !navigator.mediaDevices?.getUserMedia
    ) {
      setCameraError(
        "Camera capture is unavailable in this browser. Use Upload Photo instead.",
      );
      return;
    }

    setIsStartingCamera(true);
    setCameraError(null);
    stopCamera();

    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: {
          facingMode: { ideal: "environment" },
          width: { ideal: 1920 },
        },
        audio: false,
      });

      streamRef.current = stream;
      const videoEl = videoRef.current;
      if (videoEl) {
        videoEl.srcObject = stream;
        await videoEl.play();
      }

      const videoTrack = stream.getVideoTracks()[0];
      await applyNativeZoomIfSupported(videoTrack, zoomLevel);
      setIsCameraActive(true);
    } catch (error: unknown) {
      stopCamera();
      const message =
        error instanceof Error
          ? error.message
          : "Unable to access the rear camera.";
      setCameraError(
        `${message} Grant camera permission or use Upload Photo.`,
      );
    } finally {
      setIsStartingCamera(false);
    }
  }, [applyNativeZoomIfSupported, stopCamera, zoomLevel]);

  const setZoomLevel = useCallback(
    async (zoom: CameraZoomLevel) => {
      setZoomState(zoom);
      const videoTrack = streamRef.current?.getVideoTracks()[0];
      await applyNativeZoomIfSupported(videoTrack, zoom);
    },
    [applyNativeZoomIfSupported],
  );

  const capturePhoto = useCallback(async (): Promise<CapturedBoardPhoto | null> => {
    const videoEl = videoRef.current;
    if (!videoEl || videoEl.videoWidth === 0 || videoEl.videoHeight === 0) {
      setCameraError("Camera feed is not ready yet.");
      return null;
    }

    const srcW = videoEl.videoWidth;
    const srcH = videoEl.videoHeight;

    // If 3x zoom is active without native hardware zoom, apply a crisp center 1/3 crop.
    const useCropFallback = zoomLevel === 3 && !nativeZoomSupported;
    const cropFactor = useCropFallback ? 1 / 3 : 1;
    const cropW = Math.round(srcW * cropFactor);
    const cropH = Math.round(srcH * cropFactor);
    const sx = Math.round((srcW - cropW) * 0.5);
    const sy = Math.round((srcH - cropH) * 0.5);

    const outScale = useCropFallback ? Math.min(2, MAX_UPLOAD_DIMENSION / Math.max(cropW, cropH)) : 1;
    const outW = Math.max(1, Math.round(cropW * outScale));
    const outH = Math.max(1, Math.round(cropH * outScale));

    const canvas = document.createElement("canvas");
    canvas.width = outW;
    canvas.height = outH;
    const ctx = canvas.getContext("2d");
    if (!ctx) {
      setCameraError("2D canvas context unavailable for photo capture.");
      return null;
    }

    ctx.drawImage(videoEl, sx, sy, cropW, cropH, 0, 0, outW, outH);
    const rawDataUrl = canvas.toDataURL("image/jpeg", 0.8);
    const autoCrop = await autoCropBoard(rawDataUrl);
    const photo: CapturedBoardPhoto = {
      dataUrl: autoCrop.originalImageUrl,
      width: autoCrop.originalWidth,
      height: autoCrop.originalHeight,
      originalImageUrl: autoCrop.originalImageUrl,
      croppedImageUrl: autoCrop.croppedImageUrl,
      croppedWidth: autoCrop.croppedWidth,
      croppedHeight: autoCrop.croppedHeight,
      cropRegion: autoCrop.cropRegion,
      trimmedPercent: autoCrop.trimmedPercent,
      autoCropMs: autoCrop.autoCropMs,
      source: "camera",
    };

    setCapturedPhoto(photo);
    return photo;
  }, [nativeZoomSupported, zoomLevel]);

  const uploadImageFile = useCallback(
    async (file: File): Promise<CapturedBoardPhoto> => {
      const rawUrl = await readFileAsDataUrl(file);
      const img = await decodeImage(rawUrl);
      const naturalW = img.naturalWidth || img.width;
      const naturalH = img.naturalHeight || img.height;

      const scale = Math.min(
        1,
        MAX_UPLOAD_DIMENSION / Math.max(naturalW, naturalH),
      );
      const outW = Math.max(1, Math.round(naturalW * scale));
      const outH = Math.max(1, Math.round(naturalH * scale));

      const canvas = document.createElement("canvas");
      canvas.width = outW;
      canvas.height = outH;
      const ctx = canvas.getContext("2d");
      if (!ctx) {
        throw new Error("2D canvas context unavailable for image upload.");
      }

      ctx.drawImage(img, 0, 0, outW, outH);
      const resizedDataUrl = canvas.toDataURL("image/jpeg", 0.8);
      const autoCrop = await autoCropBoard(resizedDataUrl);
      const photo: CapturedBoardPhoto = {
        dataUrl: autoCrop.originalImageUrl,
        width: autoCrop.originalWidth,
        height: autoCrop.originalHeight,
        originalImageUrl: autoCrop.originalImageUrl,
        croppedImageUrl: autoCrop.croppedImageUrl,
        croppedWidth: autoCrop.croppedWidth,
        croppedHeight: autoCrop.croppedHeight,
        cropRegion: autoCrop.cropRegion,
        trimmedPercent: autoCrop.trimmedPercent,
        autoCropMs: autoCrop.autoCropMs,
        source: "upload",
      };

      setCameraError(null);
      setCapturedPhoto(photo);
      return photo;
    },
    [],
  );

  const clearCapturedPhoto = useCallback(() => {
    setCapturedPhoto(null);
  }, []);

  const setTranscript = useCallback((value: string) => {
    baseTranscriptRef.current = value;
    finalSpeechRef.current = "";
    setTranscriptState(value);
  }, []);

  const clearTranscript = useCallback(() => {
    baseTranscriptRef.current = "";
    finalSpeechRef.current = "";
    setInterimTranscript("");
    setTranscriptState("");
    setSpeechError(null);
  }, []);

  const startListening = useCallback(() => {
    const SpeechCtor = getSpeechConstructor();
    if (!SpeechCtor) {
      setSpeechError(
        "Web Speech API is unavailable in this browser. Type your spoken override directly below.",
      );
      return;
    }

    if (recognitionRef.current) {
      try {
        recognitionRef.current.abort();
      } catch {
        // Ignore stale instance abort errors.
      }
    }

    const recognition = new SpeechCtor();
    recognition.continuous = true;
    recognition.interimResults = true;
    recognition.lang = "en-US";

    baseTranscriptRef.current = transcript.trim();
    finalSpeechRef.current = "";
    setSpeechError(null);
    setInterimTranscript("");

    recognition.onresult = (event: SpeechRecognitionEventLike) => {
      let latestFinal = finalSpeechRef.current;
      let currentInterim = "";

      for (let i = event.resultIndex; i < event.results.length; i++) {
        const result = event.results[i];
        const phrase = result[0]?.transcript ?? "";
        if (result.isFinal) {
          latestFinal = `${latestFinal} ${phrase}`.trim();
        } else {
          currentInterim = `${currentInterim} ${phrase}`.trim();
        }
      }

      finalSpeechRef.current = latestFinal;
      const merged = [baseTranscriptRef.current, latestFinal]
        .filter((part) => part.length > 0)
        .join(" ")
        .trim();

      setTranscriptState(merged);
      setInterimTranscript(currentInterim);
    };

    recognition.onerror = (event: SpeechRecognitionErrorEventLike) => {
      if (event.error !== "aborted" && event.error !== "no-speech") {
        setSpeechError(`Speech capture error (${event.error}). You can edit the transcript manually.`);
      }
      setIsListening(false);
      setInterimTranscript("");
    };

    recognition.onend = () => {
      setIsListening(false);
      setInterimTranscript("");
      recognitionRef.current = null;
    };

    recognitionRef.current = recognition;
    try {
      recognition.start();
      setIsListening(true);
    } catch (error: unknown) {
      recognitionRef.current = null;
      setIsListening(false);
      setSpeechError(
        error instanceof Error
          ? error.message
          : "Could not start speech recognition.",
      );
    }
  }, [transcript]);

  return {
    videoRef,
    isCameraSupported,
    isCameraActive,
    isStartingCamera,
    cameraError,
    zoomLevel,
    nativeZoomSupported,
    capturedPhoto,
    isSpeechSupported,
    isListening,
    transcript,
    interimTranscript,
    speechError,
    startCamera,
    stopCamera,
    setZoomLevel,
    capturePhoto,
    uploadImageFile,
    clearCapturedPhoto,
    startListening,
    stopListening,
    setTranscript,
    clearTranscript,
  };
}
