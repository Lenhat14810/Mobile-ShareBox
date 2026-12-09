export const IMAGE_LIMIT = 10 * 1024 * 1024;
export class InvalidImage extends Error {}

type ImageMime = "image/jpeg" | "image/png" | "image/webp";

const EXTENSION_MIME = new Map<string, ImageMime>([
  [".jpg", "image/jpeg"],
  [".jpeg", "image/jpeg"],
  [".png", "image/png"],
  [".webp", "image/webp"],
]);
export const IMAGE_MIME_TYPES = new Set<string>(EXTENSION_MIME.values());

const JPEG_SIGNATURE = [0xff, 0xd8, 0xff];
const PNG_SIGNATURE = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];
const RIFF_SIGNATURE = [0x52, 0x49, 0x46, 0x46];
const WEBP_SIGNATURE = [0x57, 0x45, 0x42, 0x50];

export function declaredImageMime(contentType: string | null, extension: string | null): ImageMime | null {
  const expected = EXTENSION_MIME.get(extension?.toLowerCase() ?? "");
  return expected && contentType?.trim().toLowerCase() === expected ? expected : null;
}

function matches(bytes: Uint8Array, signature: number[], offset = 0) {
  return bytes.length >= offset + signature.length &&
    signature.every((value, index) => bytes[offset + index] === value);
}

// A signature is a format hint, not a guarantee that the image can be decoded.
export function checkImageSignature(bytes: Uint8Array, mime: ImageMime) {
  if (bytes.length > IMAGE_LIMIT) throw new InvalidImage();
  const matched = mime === "image/jpeg" ? matches(bytes, JPEG_SIGNATURE)
    : mime === "image/png" ? matches(bytes, PNG_SIGNATURE)
    : matches(bytes, RIFF_SIGNATURE) && matches(bytes, WEBP_SIGNATURE, 8);
  if (!matched) throw new InvalidImage();
}
