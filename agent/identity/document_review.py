"""Local, bounded document extraction and advisory profile comparison.

The comparison does not authenticate the issuer, establish liveness, or approve identity.
"""
from datetime import date
import re
import shutil
import subprocess
import unicodedata
import pymupdf

MAX_BYTES = 2 * 1024 * 1024
MAX_PAGES = 3
MAX_TEXT = 12000
MAX_PIXELS = 10_000_000


def _normalized(value: str) -> str:
    decomposed = unicodedata.normalize("NFKD", value).upper()
    return "".join(c for c in decomposed if c.isascii() and c.isalnum())


def compare_text(text: str, full_name: str, birth_date: str, document_number: str) -> dict:
    """Return only match flags; callers must not treat them as identity verification."""
    if not all(isinstance(v, str) and v.strip() for v in (full_name, birth_date, document_number)):
        raise ValueError("profile fields are required")
    if len(full_name) > 200 or len(document_number) > 80:
        raise ValueError("profile fields are too long")
    dob = date.fromisoformat(birth_date)
    normalized_text = _normalized(text)
    name = _normalized(full_name)
    number = _normalized(document_number)
    if len(name) < 3 or len(number) < 4:
        raise ValueError("profile fields are too short")
    formats = (dob.strftime("%d%m%Y"), dob.strftime("%Y%m%d"), dob.strftime("%d%b%Y").upper())
    return {"nameMatch": name in normalized_text,
            "dateOfBirthMatch": any(_normalized(value) in normalized_text for value in formats),
            "documentNumberMatch": number in normalized_text,
            "assurance": "document_match_only",
            "humanReviewRequired": True}


def extract_text(data: bytes, content_type: str, *, ocr=None) -> str:
    """Extract at most three pages with no network and no user-controlled commands."""
    if not data or len(data) > MAX_BYTES:
        raise ValueError("invalid document size")
    formats = {"application/pdf": "pdf", "image/png": "png", "image/jpeg": "jpeg"}
    if content_type not in formats:
        raise ValueError("unsupported document type")
    if content_type == "application/pdf" and not data.startswith(b"%PDF-"):
        raise ValueError("invalid PDF")
    if content_type == "image/png" and not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError("invalid PNG")
    if content_type == "image/jpeg" and not data.startswith(b"\xff\xd8\xff"):
        raise ValueError("invalid JPEG")
    try:
        doc = pymupdf.open(stream=data, filetype=formats[content_type])
    except Exception as exc:
        raise ValueError("unreadable document") from exc
    try:
        if doc.needs_pass or doc.page_count < 1 or doc.page_count > MAX_PAGES:
            raise ValueError("encrypted or oversized document")
        parts = []
        for page in doc:
            text = page.get_text("text")
            if not text.strip():
                rect = page.rect
                if rect.width <= 0 or rect.height <= 0 or rect.width * rect.height * 2.25 > MAX_PIXELS:
                    raise ValueError("document page too large")
                image = page.get_pixmap(matrix=pymupdf.Matrix(1.5, 1.5), alpha=False).tobytes("png")
                text = (ocr or _tesseract)(image)
            parts.append(text)
            if sum(len(part) for part in parts) > MAX_TEXT:
                raise ValueError("extracted text too large")
        return "\n".join(parts)
    finally:
        doc.close()


def _tesseract(png: bytes) -> str:
    executable = shutil.which("tesseract")
    if not executable:
        raise ValueError("local OCR is unavailable")
    try:
        result = subprocess.run([executable, "stdin", "stdout", "--psm", "6"], input=png,
                                stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, timeout=5, check=True)
    except (OSError, subprocess.SubprocessError) as exc:
        raise ValueError("local OCR failed") from exc
    if len(result.stdout) > MAX_TEXT * 4:
        raise ValueError("OCR output too large")
    return result.stdout.decode("utf-8", errors="strict")
