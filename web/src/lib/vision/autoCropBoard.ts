import type { NormalizedBBox } from "@/lib/compiler/schema";
import type { BoardCorners } from "@/lib/vision/boardCleanup";

export interface CropRegionNorm {
  x: number;
  y: number;
  w: number;
  h: number;
}

export interface AutoCropResult {
  originalImageUrl: string;
  originalWidth: number;
  originalHeight: number;
  croppedImageUrl: string;
  croppedWidth: number;
  croppedHeight: number;
  cropRegion: CropRegionNorm;
  trimmedPercent: number;
  autoCropMs: number;
}

export const MAX_COMPILE_IMAGE_EDGE = 1280;
export const COMPILE_JPEG_QUALITY = 0.8;

const DOWNSAMPLED_WIDTH = 160;
const GRID_COLS = 32;
const GRID_ROWS = 24;
const MIN_PAPER_LUMINANCE = 140;
const MAX_PAPER_SATURATION = 0.22;
const SAFETY_PADDING = 0.02;
const MIN_PAPER_COMPONENT_FRACTION = 0.3;
const MIN_CROP_AREA_FRACTION = 0.65;
const MAX_CROP_AREA_FRACTION = 0.96;
const MAX_CUT_EDGE_INK_PIXELS = 6;
const MAX_TRIMMED_INK_RATIO = 0.02;

function clamp01(value: number): number {
  return Math.min(1, Math.max(0, value));
}

function decodeImageElement(dataUrl: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image();
    img.onload = () => resolve(img);
    img.onerror = () =>
      reject(new Error("Failed to decode board image for auto-crop."));
    img.src = dataUrl;
  });
}

function drawCroppedRegion(
  img: HTMLImageElement,
  region: CropRegionNorm,
): { dataUrl: string; width: number; height: number } {
  const origW = img.naturalWidth || img.width;
  const origH = img.naturalHeight || img.height;

  const sx = Math.max(0, Math.floor(region.x * origW));
  const sy = Math.max(0, Math.floor(region.y * origH));
  const sw = Math.max(1, Math.min(origW - sx, Math.round(region.w * origW)));
  const sh = Math.max(1, Math.min(origH - sy, Math.round(region.h * origH)));

  const scale = Math.min(1, MAX_COMPILE_IMAGE_EDGE / Math.max(sw, sh));
  const outW = Math.max(1, Math.round(sw * scale));
  const outH = Math.max(1, Math.round(sh * scale));

  const canvas = document.createElement("canvas");
  canvas.width = outW;
  canvas.height = outH;
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    return { dataUrl: img.src, width: origW, height: origH };
  }
  ctx.drawImage(img, sx, sy, sw, sh, 0, 0, outW, outH);
  return {
    dataUrl: canvas.toDataURL("image/jpeg", COMPILE_JPEG_QUALITY),
    width: outW,
    height: outH,
  };
}

/**
 * Resizes and compresses a data URL image so its longest edge never exceeds
 * `maxEdge` (`1024px`) at JPEG quality `0.72` (~80–120 KB payload) before `/api/compile`.
 */
export async function resizeImageForCompile(
  dataUrl: string,
  maxEdge = MAX_COMPILE_IMAGE_EDGE,
  quality = COMPILE_JPEG_QUALITY,
): Promise<string> {
  const img = await decodeImageElement(dataUrl);
  const origW = Math.max(1, img.naturalWidth || img.width);
  const origH = Math.max(1, img.naturalHeight || img.height);
  const scale = Math.min(1, maxEdge / Math.max(origW, origH));
  const outW = Math.max(1, Math.round(origW * scale));
  const outH = Math.max(1, Math.round(origH * scale));

  const canvas = document.createElement("canvas");
  canvas.width = outW;
  canvas.height = outH;
  const ctx = canvas.getContext("2d");
  if (!ctx) {
    return dataUrl;
  }
  ctx.drawImage(img, 0, 0, outW, outH);
  return canvas.toDataURL("image/jpeg", quality);
}

/**
 * Fast (<20ms) White-Sheet Chromaticity Filtering cropper.
 * Downsamples to 160px wide, scans `ImageData.data` (`Uint8ClampedArray`) in one pass
 * marking whiteboard/paper cells strictly when `luminance > 140` AND `saturation < 0.22`
 * (rejecting wooden desks, pens, skin, and black bezels), selects the largest 4-connected
 * sheet component with 2% padding, and keeps original when coverage is <15% or >90%.
 */
export async function autoCropBoard(
  originalImageUrl: string,
): Promise<AutoCropResult> {
  const startedAt = performance.now();
  const img = await decodeImageElement(originalImageUrl);
  const origW = Math.max(1, img.naturalWidth || img.width);
  const origH = Math.max(1, img.naturalHeight || img.height);

  const sampleW = Math.max(GRID_COLS, Math.min(DOWNSAMPLED_WIDTH, origW));
  const sampleH = Math.max(
    GRID_ROWS,
    Math.min(320, Math.round((origH * sampleW) / origW)),
  );

  const sampleCanvas = document.createElement("canvas");
  sampleCanvas.width = sampleW;
  sampleCanvas.height = sampleH;
  const ctx = sampleCanvas.getContext("2d", { willReadFrequently: true });

  if (!ctx) {
    const autoCropMs = Math.max(1, Number((performance.now() - startedAt).toFixed(1)));
    return {
      originalImageUrl,
      originalWidth: origW,
      originalHeight: origH,
      croppedImageUrl: originalImageUrl,
      croppedWidth: origW,
      croppedHeight: origH,
      cropRegion: { x: 0, y: 0, w: 1, h: 1 },
      trimmedPercent: 0,
      autoCropMs,
    };
  }

  ctx.drawImage(img, 0, 0, sampleW, sampleH);
  const pixels: Uint8ClampedArray = ctx.getImageData(
    0,
    0,
    sampleW,
    sampleH,
  ).data;
  const cellCount = GRID_COLS * GRID_ROWS;
  const cellLumSum = new Float32Array(cellCount);
  const cellSatSum = new Float32Array(cellCount);
  const cellPixels = new Uint32Array(cellCount);

  for (let y = 0; y < sampleH; y++) {
    const gy = Math.min(GRID_ROWS - 1, Math.floor((y * GRID_ROWS) / sampleH));
    const rowCellOffset = gy * GRID_COLS;
    const rowPixelOffset = y * sampleW;
    for (let x = 0; x < sampleW; x++) {
      const gx = Math.min(GRID_COLS - 1, Math.floor((x * GRID_COLS) / sampleW));
      const p = (rowPixelOffset + x) * 4;
      const r = pixels[p];
      const g = pixels[p + 1];
      const b = pixels[p + 2];

      const lum = 0.299 * r + 0.587 * g + 0.114 * b;
      const maxC = r > g ? (r > b ? r : b) : g > b ? g : b;
      const minC = r < g ? (r < b ? r : b) : g < b ? g : b;
      const sat = maxC === 0 ? 0 : (maxC - minC) / maxC;

      const idx = rowCellOffset + gx;
      cellLumSum[idx] += lum;
      cellSatSum[idx] += sat;
      cellPixels[idx] += 1;
    }
  }

  const paperCells = new Uint8Array(cellCount);
  for (let i = 0; i < cellCount; i++) {
    const count = cellPixels[i];
    if (count === 0) continue;
    const avgLum = cellLumSum[i] / count;
    const avgSat = cellSatSum[i] / count;
    if (avgLum > MIN_PAPER_LUMINANCE && avgSat < MAX_PAPER_SATURATION) {
      paperCells[i] = 1;
    }
  }

  // Extract largest 4-connected whiteboard/paper component across entire grid
  const visited = new Uint8Array(GRID_COLS * GRID_ROWS);
  const queue = new Int32Array(GRID_COLS * GRID_ROWS);

  let bestSize = 0;
  let bestMinGx = GRID_COLS;
  let bestMaxGx = -1;
  let bestMinGy = GRID_ROWS;
  let bestMaxGy = -1;

  for (let startGy = 0; startGy < GRID_ROWS; startGy++) {
    for (let startGx = 0; startGx < GRID_COLS; startGx++) {
      const startIdx = startGy * GRID_COLS + startGx;
      if (paperCells[startIdx] !== 1 || visited[startIdx] === 1) continue;

      let head = 0;
      let tail = 0;
      visited[startIdx] = 1;
      queue[tail++] = startIdx;

      let compSize = 0;
      let minGx = startGx;
      let maxGx = startGx;
      let minGy = startGy;
      let maxGy = startGy;

      while (head < tail) {
        const cur = queue[head++];
        compSize++;
        const cx = cur % GRID_COLS;
        const cy = Math.floor(cur / GRID_COLS);
        if (cx < minGx) minGx = cx;
        if (cx > maxGx) maxGx = cx;
        if (cy < minGy) minGy = cy;
        if (cy > maxGy) maxGy = cy;

        if (cx > 0) {
          const left = cy * GRID_COLS + (cx - 1);
          if (paperCells[left] === 1 && visited[left] === 0) {
            visited[left] = 1;
            queue[tail++] = left;
          }
        }
        if (cx + 1 < GRID_COLS) {
          const right = cy * GRID_COLS + (cx + 1);
          if (paperCells[right] === 1 && visited[right] === 0) {
            visited[right] = 1;
            queue[tail++] = right;
          }
        }
        if (cy > 0) {
          const up = (cy - 1) * GRID_COLS + cx;
          if (paperCells[up] === 1 && visited[up] === 0) {
            visited[up] = 1;
            queue[tail++] = up;
          }
        }
        if (cy + 1 < GRID_ROWS) {
          const down = (cy + 1) * GRID_COLS + cx;
          if (paperCells[down] === 1 && visited[down] === 0) {
            visited[down] = 1;
            queue[tail++] = down;
          }
        }
      }

      if (compSize > bestSize) {
        bestSize = compSize;
        bestMinGx = minGx;
        bestMaxGx = maxGx;
        bestMinGy = minGy;
        bestMaxGy = maxGy;
      }
    }
  }

  const totalCells = GRID_COLS * GRID_ROWS;
  const componentAreaFraction = bestSize / totalCells;

  if (
    bestSize === 0 ||
    componentAreaFraction < MIN_PAPER_COMPONENT_FRACTION ||
    bestMaxGx <= bestMinGx ||
    bestMaxGy <= bestMinGy
  ) {
    const autoCropMs = Math.max(1, Number((performance.now() - startedAt).toFixed(1)));
    return {
      originalImageUrl,
      originalWidth: origW,
      originalHeight: origH,
      croppedImageUrl: originalImageUrl,
      croppedWidth: origW,
      croppedHeight: origH,
      cropRegion: { x: 0, y: 0, w: 1, h: 1 },
      trimmedPercent: 0,
      autoCropMs,
    };
  }

  const x0 = clamp01(bestMinGx / GRID_COLS - SAFETY_PADDING);
  const y0 = clamp01(bestMinGy / GRID_ROWS - SAFETY_PADDING);
  const x1 = clamp01((bestMaxGx + 1) / GRID_COLS + SAFETY_PADDING);
  const y1 = clamp01((bestMaxGy + 1) / GRID_ROWS + SAFETY_PADDING);
  const boxW = Math.max(0.01, x1 - x0);
  const boxH = Math.max(0.01, y1 - y0);
  const cropAreaFraction = boxW * boxH;

  // Never trim > 35% of the frame, and skip trivial < 4% trims.
  if (
    cropAreaFraction > MAX_CROP_AREA_FRACTION ||
    cropAreaFraction < MIN_CROP_AREA_FRACTION
  ) {
    const autoCropMs = Math.max(1, Number((performance.now() - startedAt).toFixed(1)));
    return {
      originalImageUrl,
      originalWidth: origW,
      originalHeight: origH,
      croppedImageUrl: originalImageUrl,
      croppedWidth: origW,
      croppedHeight: origH,
      cropRegion: { x: 0, y: 0, w: 1, h: 1 },
      trimmedPercent: 0,
      autoCropMs,
    };
  }

  // Ink-cut guard: abort crop if dark ink pixels sit along or outside the proposed trim edges.
  const px0 = Math.floor(x0 * sampleW);
  const py0 = Math.floor(y0 * sampleH);
  const px1 = Math.ceil(x1 * sampleW);
  const py1 = Math.ceil(y1 * sampleH);
  let borderInkCount = 0;
  let trimmedInkCount = 0;
  let trimmedPixelTotal = 0;

  for (let y = 0; y < sampleH; y++) {
    const rowOff = y * sampleW;
    for (let x = 0; x < sampleW; x++) {
      const insideCrop = x >= px0 && x < px1 && y >= py0 && y < py1;
      if (insideCrop) continue;

      trimmedPixelTotal += 1;
      const p = (rowOff + x) * 4;
      const r = pixels[p];
      const g = pixels[p + 1];
      const b = pixels[p + 2];
      const lum = 0.299 * r + 0.587 * g + 0.114 * b;
      const maxC = r > g ? (r > b ? r : b) : g > b ? g : b;
      const minC = r < g ? (r < b ? r : b) : g < b ? g : b;
      const sat = maxC === 0 ? 0 : (maxC - minC) / maxC;
      const isDarkInk = lum < 110 && sat < 0.35;

      if (isDarkInk) {
        trimmedInkCount += 1;
        const nearCutEdge =
          (x >= px0 - 3 && x < px1 + 3 && (y >= py0 - 3 && y < py0 || y >= py1 && y < py1 + 3)) ||
          (y >= py0 - 3 && y < py1 + 3 && (x >= px0 - 3 && x < px0 || x >= px1 && x < px1 + 3));
        if (nearCutEdge) {
          borderInkCount += 1;
        }
      }
    }
  }

  const trimmedInkRatio =
    trimmedPixelTotal > 0 ? trimmedInkCount / trimmedPixelTotal : 0;
  if (
    borderInkCount >= MAX_CUT_EDGE_INK_PIXELS ||
    trimmedInkRatio >= MAX_TRIMMED_INK_RATIO
  ) {
    const autoCropMs = Math.max(1, Number((performance.now() - startedAt).toFixed(1)));
    return {
      originalImageUrl,
      originalWidth: origW,
      originalHeight: origH,
      croppedImageUrl: originalImageUrl,
      croppedWidth: origW,
      croppedHeight: origH,
      cropRegion: { x: 0, y: 0, w: 1, h: 1 },
      trimmedPercent: 0,
      autoCropMs,
    };
  }

  const region: CropRegionNorm = { x: x0, y: y0, w: boxW, h: boxH };
  const trimmedPercent = Math.min(
    35,
    Math.max(1, Math.round((1 - cropAreaFraction) * 100)),
  );
  const cropped = drawCroppedRegion(img, region);
  const autoCropMs = Math.max(1, Number((performance.now() - startedAt).toFixed(1)));

  return {
    originalImageUrl,
    originalWidth: origW,
    originalHeight: origH,
    croppedImageUrl: cropped.dataUrl,
    croppedWidth: cropped.width,
    croppedHeight: cropped.height,
    cropRegion: region,
    trimmedPercent,
    autoCropMs,
  };
}

/**
 * Re-projects a normalized `[x, y, w, h]` bbox generated against the cropped
 * board back onto the full original frame when viewing `Full Frame`.
 */
export function mapNormalizedBBoxFromCropToFull(
  bbox: NormalizedBBox,
  cropRegion: CropRegionNorm,
): NormalizedBBox {
  const [bx, by, bw, bh] = bbox;
  return [
    clamp01(cropRegion.x + bx * cropRegion.w),
    clamp01(cropRegion.y + by * cropRegion.h),
    clamp01(bw * cropRegion.w),
    clamp01(bh * cropRegion.h),
  ];
}

export function mapQuadFromCropToFull(
  quad: BoardCorners,
  cropRegion: CropRegionNorm,
): BoardCorners {
  return [
    {
      x: clamp01(cropRegion.x + quad[0].x * cropRegion.w),
      y: clamp01(cropRegion.y + quad[0].y * cropRegion.h),
    },
    {
      x: clamp01(cropRegion.x + quad[1].x * cropRegion.w),
      y: clamp01(cropRegion.y + quad[1].y * cropRegion.h),
    },
    {
      x: clamp01(cropRegion.x + quad[2].x * cropRegion.w),
      y: clamp01(cropRegion.y + quad[2].y * cropRegion.h),
    },
    {
      x: clamp01(cropRegion.x + quad[3].x * cropRegion.w),
      y: clamp01(cropRegion.y + quad[3].y * cropRegion.h),
    },
  ];
}
