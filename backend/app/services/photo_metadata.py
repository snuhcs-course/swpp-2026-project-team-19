"""Remove metadata from a photo before any copy of it goes to an outside service (the model,
CLOVA): EXIF (GPS), XMP, ICC, JPEG comments, PNG text and eXIf chunks, and the extra pictures
of a multi-picture (MPO) JPEG.

The EXIF orientation is applied first, the same way app/extraction/image.py prepare_image does
it (rotate, JPEG q95), so the result needs no rotation and prepare_image sends it unchanged.
Otherwise a JPEG with metadata is re-encoded as JPEG q95 and a PNG re-saved as PNG (lossless).
A photo without metadata comes back as the same bytes. Pixel size never changes.

This runs before the frozen extraction code (app/extraction, pinned by ai/eval/p30_extract.py),
so that code and the I3 evaluation stay as they were.
"""

import io

from PIL import Image, ImageOps

JPEG_QUALITY = 95  # the same as app/extraction/image.py
FORMATS = {"image/jpeg": ("JPEG", "MPO"), "image/png": ("PNG",)}
# JPEG segments that carry no metadata: JFIF (APP0) and the Adobe colour transform (APP14).
PLAIN_JPEG_SEGMENTS = {"APP0", "APP14"}
# PNG info keys that describe the pixels only. Anything else (eXIf, tEXt/iTXt/zTXt, XMP, ICC) is metadata.
PLAIN_PNG_INFO = {"dpi", "gamma", "srgb", "chromaticity", "aspect", "transparency"}


def _has_metadata(im: Image.Image) -> bool:
    if im.format == "MPO":  # the extra pictures carry their own EXIF
        return True
    if im.format == "JPEG":
        segments = {name for name, _ in getattr(im, "applist", [])}
        return bool(segments - PLAIN_JPEG_SEGMENTS) or "comment" in im.info or "exif" in im.info
    im.load()  # PNG text chunks after the image data are read only on load
    return bool(set(im.info) - PLAIN_PNG_INFO)


def strip_metadata(data: bytes, mime_type: str) -> tuple[bytes, str]:
    """(bytes, MIME type) without metadata. Anything that is not a readable JPEG/PNG of that MIME
    type comes back unchanged, so the extractor rejects it as before."""
    expected = FORMATS.get(mime_type)
    if expected is None or not data:
        return data, mime_type
    try:
        with Image.open(io.BytesIO(data)) as im:
            if im.format not in expected:
                return data, mime_type
            out = io.BytesIO()
            if im.getexif().get(0x0112) not in (None, 1):
                ImageOps.exif_transpose(im).convert("RGB").save(out, format="JPEG", quality=JPEG_QUALITY)
                return out.getvalue(), "image/jpeg"
            if not _has_metadata(im):
                return data, mime_type
            # Pillow falls back to im.info for some chunks (PNG ICC, transparency), so keep only
            # the pixel-describing keys and pass nothing else to save().
            if mime_type == "image/png":
                clean = im.copy()
                clean.info = {k: v for k, v in im.info.items() if k in PLAIN_PNG_INFO}
                clean.save(out, format="PNG")
            else:
                clean = im.convert("RGB")
                clean.info = {}
                clean.save(out, format="JPEG", quality=JPEG_QUALITY)
            return out.getvalue(), mime_type
    except (OSError, ValueError, SyntaxError, EOFError, Image.DecompressionBombError):
        return data, mime_type
