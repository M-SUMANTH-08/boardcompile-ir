import type { NormalizedBBox } from "@/lib/compiler/schema";

export interface Point2D {
  x: number;
  y: number;
}

/**
 * Four corner points ordered clockwise `[topLeft, topRight, bottomRight, bottomLeft]`
 * in normalized `[0, 1]` coordinates relative to the raw captured image.
 */
export type BoardCorners = [Point2D, Point2D, Point2D, Point2D];

/**
 * Row-major 3x3 projective transformation matrix.
 */
export type Matrix3x3 = [
  number,
  number,
  number,
  number,
  number,
  number,
  number,
  number,
  number,
];

export interface BoardCleanupOptions {
  maxDimension?: number;
  glareSuppression?: boolean;
  contrastStrength?: number;
}

export interface BoardCleanupResult {
  cleanedDataUrl: string;
  width: number;
  height: number;
  deskewMs: number;
  homography: Matrix3x3;
  inverseHomography: Matrix3x3;
}

export const DEFAULT_BOARD_CORNERS: BoardCorners = [
  { x: 0.08, y: 0.08 },
  { x: 0.92, y: 0.08 },
  { x: 0.92, y: 0.92 },
  { x: 0.08, y: 0.92 },
];

const UNIT_SQUARE: BoardCorners = [
  { x: 0, y: 0 },
  { x: 1, y: 0 },
  { x: 1, y: 1 },
  { x: 0, y: 1 },
];

function solveLinearSystem(matrix: number[][], rhs: number[]): number[] {
  const n = rhs.length;
  const aug = matrix.map((row, idx) => [...row, rhs[idx]]);

  for (let col = 0; col < n; col++) {
    let pivotRow = col;
    let maxAbs = Math.abs(aug[col][col]);
    for (let row = col + 1; row < n; row++) {
      const candidate = Math.abs(aug[row][col]);
      if (candidate > maxAbs) {
        maxAbs = candidate;
        pivotRow = row;
      }
    }

    if (maxAbs < 1e-10) {
      throw new Error(
        "Degenerate board corners: points are collinear or overlapping.",
      );
    }

    if (pivotRow !== col) {
      const temp = aug[col];
      aug[col] = aug[pivotRow];
      aug[pivotRow] = temp;
    }

    const pivot = aug[col][col];
    for (let j = col; j <= n; j++) {
      aug[col][j] /= pivot;
    }

    for (let row = 0; row < n; row++) {
      if (row === col) {
        continue;
      }
      const factor = aug[row][col];
      if (factor === 0) {
        continue;
      }
      for (let j = col; j <= n; j++) {
        aug[row][j] -= factor * aug[col][j];
      }
    }
  }

  return aug.map((row) => row[n]);
}

/**
 * Solves a 3x3 projective homography `H` mapping `src` quadrilateral to `dst`.
 * Pre-centers source coordinates around `(0.5, 0.5)` so `h22 = 1` remains
 * well-conditioned regardless of corner placement.
 */
export function solveHomography(
  src: BoardCorners,
  dst: BoardCorners,
): Matrix3x3 {
  const a: number[][] = [];
  const b: number[] = [];

  for (let i = 0; i < 4; i++) {
    const sx = src[i].x - 0.5;
    const sy = src[i].y - 0.5;
    const dx = dst[i].x;
    const dy = dst[i].y;

    a.push([sx, sy, 1, 0, 0, 0, -dx * sx, -dx * sy]);
    b.push(dx);

    a.push([0, 0, 0, sx, sy, 1, -dy * sx, -dy * sy]);
    b.push(dy);
  }

  const [h00, h01, h02, h10, h11, h12, h20, h21] = solveLinearSystem(a, b);

  // Compose with centering translation T(x - 0.5, y - 0.5).
  return [
    h00,
    h01,
    h02 - 0.5 * h00 - 0.5 * h01,
    h10,
    h11,
    h12 - 0.5 * h10 - 0.5 * h11,
    h20,
    h21,
    1 - 0.5 * h20 - 0.5 * h21,
  ];
}

/**
 * Computes the exact inverse of a 3x3 matrix via cofactor expansion.
 */
export function invertMatrix3x3(m: Matrix3x3): Matrix3x3 {
  const [a, b, c, d, e, f, g, h, i] = m;

  const c00 = e * i - f * h;
  const c01 = -(d * i - f * g);
  const c02 = d * h - e * g;

  const c10 = -(b * i - c * h);
  const c11 = a * i - c * g;
  const c12 = -(a * h - b * g);

  const c20 = b * f - c * e;
  const c21 = -(a * f - c * d);
  const c22 = a * e - b * d;

  const det = a * c00 + b * c01 + c * c02;
  if (Math.abs(det) < 1e-12) {
    throw new Error("Homography matrix is singular and cannot be inverted.");
  }

  const invDet = 1 / det;
  return [
    c00 * invDet,
    c10 * invDet,
    c20 * invDet,
    c01 * invDet,
    c11 * invDet,
    c21 * invDet,
    c02 * invDet,
    c12 * invDet,
    c22 * invDet,
  ];
}

export function applyHomography(h: Matrix3x3, x: number, y: number): Point2D {
  const denom = h[6] * x + h[7] * y + h[8];
  if (Math.abs(denom) < 1e-9) {
    return { x, y };
  }
  return {
    x: (h[0] * x + h[1] * y + h[2]) / denom,
    y: (h[3] * x + h[4] * y + h[5]) / denom,
  };
}

/**
 * Computes both forward (`raw -> deskewed`) and inverse (`deskewed -> raw`)
 * 3x3 projective homographies for a 4-corner board selection.
 */
export function computeBoardHomographies(corners: BoardCorners): {
  homography: Matrix3x3;
  inverseHomography: Matrix3x3;
} {
  const homography = solveHomography(corners, UNIT_SQUARE);
  const inverseHomography = invertMatrix3x3(homography);
  return { homography, inverseHomography };
}

/**
 * Projects a normalized `(normX, normY)` point in deskewed whiteboard coordinates
 * back onto the raw captured photo using the inverse homography.
 */
export function projectPointToRaw(
  normX: number,
  normY: number,
  corners: BoardCorners,
): Point2D {
  const { inverseHomography } = computeBoardHomographies(corners);
  return applyHomography(inverseHomography, normX, normY);
}

/**
 * Projects a normalized `[x, y, width, height]` bounding box from deskewed coordinates
 * into a 4-point perspective quad on the raw captured photo.
 */
export function projectBBoxToRawQuad(
  bbox: NormalizedBBox,
  corners: BoardCorners,
): BoardCorners {
  const { inverseHomography } = computeBoardHomographies(corners);
  const [x, y, w, h] = bbox;
  return [
    applyHomography(inverseHomography, x, y),
    applyHomography(inverseHomography, x + w, y),
    applyHomography(inverseHomography, x + w, y + h),
    applyHomography(inverseHomography, x, y + h),
  ];
}

function clampByte(value: number): number {
  return value < 0 ? 0 : value > 255 ? 255 : Math.round(value);
}

function clampCoord(value: number, max: number): number {
  return value < 0 ? 0 : value > max ? max : value;
}

async function resolveSourceCanvas(
  source: HTMLImageElement | HTMLCanvasElement | ImageBitmap | string,
): Promise<HTMLCanvasElement> {
  if (typeof HTMLCanvasElement !== "undefined" && source instanceof HTMLCanvasElement) {
    return source;
  }

  if (typeof source === "string") {
    const image = await new Promise<HTMLImageElement>((resolve, reject) => {
      const img = new Image();
      img.onload = () => resolve(img);
      img.onerror = () =>
        reject(new Error("Failed to decode board image data URL."));
      img.src = source;
    });
    const canvas = document.createElement("canvas");
    canvas.width = image.naturalWidth || image.width;
    canvas.height = image.naturalHeight || image.height;
    const ctx = canvas.getContext("2d");
    if (!ctx) {
      throw new Error("2D canvas context unavailable.");
    }
    ctx.drawImage(image, 0, 0);
    return canvas;
  }

  const width =
    source instanceof HTMLImageElement
      ? source.naturalWidth || source.width
      : source.width;
  const height =
    source instanceof HTMLImageElement
      ? source.naturalHeight || source.height
      : source.height;

  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    throw new Error("2D canvas context unavailable.");
  }
  ctx.drawImage(source, 0, 0);
  return canvas;
}

function computeDeskewDimensions(
  srcWidth: number,
  srcHeight: number,
  corners: BoardCorners,
  maxDimension: number,
): { width: number; height: number } {
  const px = corners.map((pt) => ({
    x: pt.x * srcWidth,
    y: pt.y * srcHeight,
  }));

  const topEdge = Math.hypot(px[1].x - px[0].x, px[1].y - px[0].y);
  const bottomEdge = Math.hypot(px[2].x - px[3].x, px[2].y - px[3].y);
  const leftEdge = Math.hypot(px[3].x - px[0].x, px[3].y - px[0].y);
  const rightEdge = Math.hypot(px[2].x - px[1].x, px[2].y - px[1].y);

  const estWidth = Math.max(120, (topEdge + bottomEdge) * 0.5);
  const estHeight = Math.max(120, (leftEdge + rightEdge) * 0.5);
  const scale = Math.min(1, maxDimension / Math.max(estWidth, estHeight));

  return {
    width: Math.max(64, Math.round(estWidth * scale)),
    height: Math.max(64, Math.round(estHeight * scale)),
  };
}

/**
 * Applies glare suppression and adaptive local contrast enhancement using an
 * O(W*H) integral-image local background illumination estimate.
 */
function enhanceWhiteboardPixels(
  rgba: Uint8ClampedArray,
  width: number,
  height: number,
  glareSuppression: boolean,
  contrastStrength: number,
): void {
  const totalPixels = width * height;
  const lum = new Float32Array(totalPixels);
  const integral = new Float64Array((width + 1) * (height + 1));

  for (let y = 0; y < height; y++) {
    let rowSum = 0;
    const rowOffset = y * width;
    const intPrevRow = y * (width + 1);
    const intCurrRow = (y + 1) * (width + 1);

    for (let x = 0; x < width; x++) {
      const idx = (rowOffset + x) * 4;
      const l = 0.299 * rgba[idx] + 0.587 * rgba[idx + 1] + 0.114 * rgba[idx + 2];
      lum[rowOffset + x] = l;
      rowSum += l;
      integral[intCurrRow + x + 1] = integral[intPrevRow + x + 1] + rowSum;
    }
  }

  const radius = Math.max(10, Math.round(Math.min(width, height) * 0.045));
  const stride = width + 1;

  for (let y = 0; y < height; y++) {
    const y0 = Math.max(0, y - radius);
    const y1 = Math.min(height - 1, y + radius);
    const rowOffset = y * width;

    for (let x = 0; x < width; x++) {
      const x0 = Math.max(0, x - radius);
      const x1 = Math.min(width - 1, x + radius);

      const area = (x1 - x0 + 1) * (y1 - y0 + 1);
      const sum =
        integral[(y1 + 1) * stride + (x1 + 1)] -
        integral[y0 * stride + (x1 + 1)] -
        integral[(y1 + 1) * stride + x0] +
        integral[y0 * stride + x0];

      const localMean = sum / area;
      const pixelIdx = rowOffset + x;
      const idx = pixelIdx * 4;
      const pixelLum = lum[pixelIdx];

      // Illumination flattening against local whiteboard background.
      const illumBase = Math.max(64, localMean);
      let r = (rgba[idx] / illumBase) * 244;
      let g = (rgba[idx + 1] / illumBase) * 244;
      let b = (rgba[idx + 2] / illumBase) * 244;

      const delta = localMean - pixelLum;

      if (glareSuppression) {
        const maxCh = Math.max(rgba[idx], rgba[idx + 1], rgba[idx + 2]);
        const minCh = Math.min(rgba[idx], rgba[idx + 1], rgba[idx + 2]);
        const saturation = maxCh - minCh;
        // Compress blown-out overhead specular reflections while preserving marker strokes.
        if (pixelLum > 230 && saturation < 22 && delta < 10) {
          r = 248;
          g = 250;
          b = 252;
        }
      }

      if (delta > 8) {
        // Stroke pixel: amplify local contrast and deepen marker pigment.
        const darken = Math.min(0.82, (delta / 85) * contrastStrength);
        const factor = Math.max(0.18, 1 - darken);
        r *= factor;
        g *= factor;
        b *= factor;
      } else if (delta < 3) {
        // Clean whiteboard surface: gently pull uneven gray shading toward daylight white.
        r = r * 0.35 + 249 * 0.65;
        g = g * 0.35 + 250 * 0.65;
        b = b * 0.35 + 252 * 0.65;
      }

      rgba[idx] = clampByte(r);
      rgba[idx + 1] = clampByte(g);
      rgba[idx + 2] = clampByte(b);
      rgba[idx + 3] = 255;
    }
  }
}

/**
 * Deskews a tilted whiteboard image from 4 normalized corner points via a solved
 * 3x3 projective homography, suppresses specular glare, and boosts local contrast.
 */
export async function deskewAndEnhanceBoard(
  source: HTMLImageElement | HTMLCanvasElement | ImageBitmap | string,
  corners: BoardCorners,
  options: BoardCleanupOptions = {},
): Promise<BoardCleanupResult> {
  if (typeof document === "undefined") {
    throw new Error("Canvas board cleanup requires a browser environment.");
  }

  const startedAt =
    typeof performance !== "undefined" ? performance.now() : Date.now();

  const maxDimension = options.maxDimension ?? 1280;
  const glareSuppression = options.glareSuppression ?? true;
  const contrastStrength = options.contrastStrength ?? 1.25;

  const srcCanvas = await resolveSourceCanvas(source);
  const srcWidth = srcCanvas.width;
  const srcHeight = srcCanvas.height;
  const srcCtx = srcCanvas.getContext("2d", { willReadFrequently: true });
  if (!srcCtx) {
    throw new Error("Source 2D canvas context unavailable.");
  }

  const srcPixels = srcCtx.getImageData(0, 0, srcWidth, srcHeight).data;
  const { width: outWidth, height: outHeight } = computeDeskewDimensions(
    srcWidth,
    srcHeight,
    corners,
    maxDimension,
  );

  const { homography, inverseHomography } = computeBoardHomographies(corners);

  const outCanvas = document.createElement("canvas");
  outCanvas.width = outWidth;
  outCanvas.height = outHeight;
  const outCtx = outCanvas.getContext("2d");
  if (!outCtx) {
    throw new Error("Output 2D canvas context unavailable.");
  }

  const outImage = outCtx.createImageData(outWidth, outHeight);
  const outData = outImage.data;

  const denomX = Math.max(1, outWidth - 1);
  const denomY = Math.max(1, outHeight - 1);
  const maxSrcX = srcWidth - 1;
  const maxSrcY = srcHeight - 1;

  for (let dy = 0; dy < outHeight; dy++) {
    const v = dy / denomY;
    for (let dx = 0; dx < outWidth; dx++) {
      const u = dx / denomX;
      const rawPt = applyHomography(inverseHomography, u, v);

      const sx = clampCoord(rawPt.x * maxSrcX, maxSrcX);
      const sy = clampCoord(rawPt.y * maxSrcY, maxSrcY);

      const x0 = Math.floor(sx);
      const y0 = Math.floor(sy);
      const x1 = Math.min(maxSrcX, x0 + 1);
      const y1 = Math.min(maxSrcY, y0 + 1);
      const fx = sx - x0;
      const fy = sy - y0;

      const i00 = (y0 * srcWidth + x0) * 4;
      const i10 = (y0 * srcWidth + x1) * 4;
      const i01 = (y1 * srcWidth + x0) * 4;
      const i11 = (y1 * srcWidth + x1) * 4;

      const w00 = (1 - fx) * (1 - fy);
      const w10 = fx * (1 - fy);
      const w01 = (1 - fx) * fy;
      const w11 = fx * fy;

      const dstIdx = (dy * outWidth + dx) * 4;
      outData[dstIdx] =
        srcPixels[i00] * w00 +
        srcPixels[i10] * w10 +
        srcPixels[i01] * w01 +
        srcPixels[i11] * w11;
      outData[dstIdx + 1] =
        srcPixels[i00 + 1] * w00 +
        srcPixels[i10 + 1] * w10 +
        srcPixels[i01 + 1] * w01 +
        srcPixels[i11 + 1] * w11;
      outData[dstIdx + 2] =
        srcPixels[i00 + 2] * w00 +
        srcPixels[i10 + 2] * w10 +
        srcPixels[i01 + 2] * w01 +
        srcPixels[i11 + 2] * w11;
      outData[dstIdx + 3] = 255;
    }
  }

  enhanceWhiteboardPixels(
    outData,
    outWidth,
    outHeight,
    glareSuppression,
    contrastStrength,
  );

  outCtx.putImageData(outImage, 0, 0);
  const cleanedDataUrl = outCanvas.toDataURL("image/jpeg", 0.92);

  const finishedAt =
    typeof performance !== "undefined" ? performance.now() : Date.now();

  return {
    cleanedDataUrl,
    width: outWidth,
    height: outHeight,
    deskewMs: Math.max(1, Math.round(finishedAt - startedAt)),
    homography,
    inverseHomography,
  };
}
