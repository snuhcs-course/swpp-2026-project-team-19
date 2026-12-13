"""Metadata removal before photos go to the model or CLOVA (code audit 2026-12-13, item 1)."""

import io

from PIL import Image, PngImagePlugin

from app.extraction.image import prepare_image
from app.services.photo_metadata import strip_metadata

GPS_IFD = 0x8825
# Seoul National University, 37.459 N 126.952 E, as EXIF rationals.
GPS_SNU = {1: "N", 2: (37.0, 27.0, 32.4), 3: "E", 4: (126.0, 57.0, 7.2)}


def jpeg_bytes(size=(4, 2), orientation=None, gps=False) -> bytes:
    """A JPEG with an EXIF segment only when orientation or gps is given."""
    out = io.BytesIO()
    params = {}
    if orientation is not None or gps:
        exif = Image.Exif()
        if orientation is not None:
            exif[0x0112] = orientation
        if gps:
            exif.get_ifd(GPS_IFD).update(GPS_SNU)
        params["exif"] = exif.tobytes()
    Image.new("RGB", size, "white").save(out, format="JPEG", **params)
    return out.getvalue()


def has_gps(data: bytes) -> bool:
    with Image.open(io.BytesIO(data)) as im:
        return bool(im.getexif().get_ifd(GPS_IFD)) or b"Exif" in data


def test_gps_jpeg_is_stripped_and_keeps_pixel_size():
    data = jpeg_bytes(size=(6, 3), gps=True)
    assert has_gps(data)

    stripped, mime = strip_metadata(data, "image/jpeg")

    assert mime == "image/jpeg"
    assert not has_gps(stripped)
    with Image.open(io.BytesIO(stripped)) as im:
        assert im.size == (6, 3)
        assert not im.getexif()
        assert {name for name, _ in im.applist} <= {"APP0", "APP14"}
    # The frozen extraction step then sends it unchanged.
    assert prepare_image(stripped, mime) == (stripped, mime)


def test_rotated_gps_jpeg_is_rotated_then_stripped():
    stripped, mime = strip_metadata(jpeg_bytes(size=(4, 2), orientation=6, gps=True), "image/jpeg")

    assert mime == "image/jpeg"
    assert not has_gps(stripped)
    with Image.open(io.BytesIO(stripped)) as im:
        assert im.size == (2, 4)
    assert prepare_image(stripped, mime) == (stripped, mime)


def test_rotated_png_becomes_jpeg_like_prepare_image():
    exif = Image.Exif()
    exif[0x0112] = 6
    out = io.BytesIO()
    Image.new("RGB", (4, 2), "white").save(out, format="PNG", exif=exif.tobytes())

    stripped, mime = strip_metadata(out.getvalue(), "image/png")

    assert mime == "image/jpeg"
    assert stripped == prepare_image(out.getvalue(), "image/png")[0]


def test_jpeg_comment_xmp_and_icc_are_stripped():
    out = io.BytesIO()
    xmp = b'<x:xmpmeta xmlns:x="adobe:ns:meta/"><exif:GPSLatitude>37,27N</exif:GPSLatitude></x:xmpmeta>'
    Image.new("RGB", (4, 2), "white").save(
        out, format="JPEG", comment=b"shot at home", xmp=xmp, icc_profile=b"\0" * 128)

    stripped, _ = strip_metadata(out.getvalue(), "image/jpeg")

    assert b"shot at home" not in stripped and b"xmpmeta" not in stripped
    with Image.open(io.BytesIO(stripped)) as im:
        assert "icc_profile" not in im.info and "comment" not in im.info


def test_png_metadata_is_stripped_losslessly():
    exif = Image.Exif()
    exif.get_ifd(GPS_IFD).update(GPS_SNU)
    info = PngImagePlugin.PngInfo()
    info.add_text("Location", "37.459,126.952")
    source = Image.new("RGBA", (4, 2), (10, 20, 30, 128))
    out = io.BytesIO()
    source.save(out, format="PNG", pnginfo=info, exif=exif.tobytes())
    assert has_gps(out.getvalue())

    stripped, mime = strip_metadata(out.getvalue(), "image/png")

    assert mime == "image/png"
    assert not has_gps(stripped) and b"Location" not in stripped
    with Image.open(io.BytesIO(stripped)) as im:
        assert im.mode == "RGBA" and im.tobytes() == source.tobytes()


def test_multi_picture_jpeg_becomes_one_plain_jpeg():
    exif = Image.Exif()
    exif.get_ifd(GPS_IFD).update(GPS_SNU)
    out = io.BytesIO()
    Image.new("RGB", (4, 2), "white").save(
        out, format="MPO", save_all=True, append_images=[Image.new("RGB", (2, 1), "black")], exif=exif.tobytes())
    with Image.open(io.BytesIO(out.getvalue())) as im:
        assert im.format == "MPO"

    stripped, mime = strip_metadata(out.getvalue(), "image/jpeg")

    assert mime == "image/jpeg" and not has_gps(stripped)
    with Image.open(io.BytesIO(stripped)) as im:
        assert im.format == "JPEG" and im.size == (4, 2)


def test_photos_without_metadata_and_unreadable_input_are_unchanged():
    plain_jpeg = jpeg_bytes()
    out = io.BytesIO()
    Image.new("RGB", (4, 2), "white").save(out, format="PNG")
    plain_png = out.getvalue()

    assert strip_metadata(plain_jpeg, "image/jpeg") == (plain_jpeg, "image/jpeg")
    assert strip_metadata(plain_png, "image/png") == (plain_png, "image/png")
    # Left to the extractor to reject, as before.
    for data, mime in [(b"\xff\xd8\xff\xe0broken", "image/jpeg"), (plain_png, "image/jpeg"),
                       (b"%PDF-1.7", "application/pdf"), (b"", "image/png")]:
        assert strip_metadata(data, mime) == (data, mime)
