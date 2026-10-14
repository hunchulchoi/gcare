"""Verify synthetic uploads against NativeServletFixture --enable-image-credentials."""
import argparse
import http.cookiejar
from html.parser import HTMLParser
import json
from pathlib import Path
import urllib.error
import urllib.parse
import urllib.request
import uuid


class PageMetadata(HTMLParser):
    def __init__(self):
        super().__init__()
        self.values = {}

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "meta" and values.get("name") in ("csrf-token", "csrf-header"):
            self.values[values["name"]] = values.get("content")


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("url", help="NATIVE_URL from the isolated fixture")
    args.add_argument("directory", type=Path, help="NATIVE_BASE containing synthetic images")
    options = args.parse_args()
    parsed = urllib.parse.urlsplit(options.url)
    if (parsed.scheme != "http" or parsed.hostname != "127.0.0.1" or not parsed.port
            or parsed.username or parsed.password or parsed.query or parsed.fragment
            or parsed.path != "/gcare/caregiver/credentials"):
        args.error("Use the loopback NativeServletFixture URL")
    base = f"http://127.0.0.1:{parsed.port}/gcare"
    client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def request(path, method="GET", body=None, headers=None):
        call = urllib.request.Request(base + path, data=body, method=method,
                                      headers={"Accept": "application/json", **(headers or {})})
        try:
            response = client.open(call, timeout=10)
        except urllib.error.HTTPError as failure:
            response = failure
        with response:
            content = response.read()
            return response.status, content

    code, html = request("/caregiver/credentials")
    assert code == 200, code
    metadata = PageMetadata()
    metadata.feed(html.decode("utf-8"))
    csrf = {metadata.values["csrf-header"]: metadata.values["csrf-token"]}
    code, content = request("/api/caregiver/credentials/form-policy")
    policy = json.loads(content)
    assert code == 200 and policy["maxImagePixels"] == 4 and policy["uploadAvailable"]
    assert {"PNG", "JPEG"}.issubset(policy["formats"])

    def count():
        code, content = request("/api/caregiver/credentials")
        assert code == 200, code
        return json.loads(content)["total"]

    def upload(filename, media_type, content, expected, use_csrf=True, extra=False):
        boundary = "synthetic-" + uuid.uuid4().hex
        body = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; '
                f'filename="{filename}"\r\nContent-Type: {media_type}\r\n\r\n').encode() + content + b"\r\n"
        if extra:
            body += (f'--{boundary}\r\nContent-Disposition: form-data; name="ownerId"'
                     '\r\n\r\nforged-owner\r\n').encode()
        body += f"--{boundary}--\r\n".encode()
        headers = {"Content-Type": "multipart/form-data; boundary=" + boundary,
                   "Idempotency-Key": str(uuid.uuid4()), **(csrf if use_csrf else {})}
        code, result = request("/api/caregiver/credentials/QUALIFICATION/versions", "POST", body, headers)
        assert code == expected, (filename, code, expected, result.decode()[:200])
        return json.loads(result)

    initial = count()
    png = (options.directory / "synthetic.png").read_bytes()
    jpeg = (options.directory / "synthetic.jpg").read_bytes()
    for name, media_type, data in (("합성.png", "image/png", png), ("합성.jpg", "image/jpeg", jpeg)):
        result = upload(name, media_type, data, 201)
        assert result["scanStatus"] == "QUARANTINED" and result["byteSize"] == len(data)
        assert result["filename"] == name and result["mediaType"] == media_type
        code, _ = request("/api/caregiver/credentials/versions/" + result["credentialId"] + "/content")
        assert code == 423, code
    crc = bytearray(png)
    crc[29] ^= 1
    failures = [
        ("no-csrf.png", "image/png", png, 403, False, False),
        ("header.png", "image/png", png[:9], 400, True, False),
        ("truncated.jpg", "image/jpeg", jpeg[:len(jpeg)//2], 400, True, False),
        ("crc.png", "image/png", bytes(crc), 400, True, False),
        ("large.png", "image/png", (options.directory / "too-many-pixels.png").read_bytes(), 413, True, False),
        ("size.png", "image/png", png + bytes(4096), 413, True, False),
        ("spoof.jpg", "image/jpeg", png, 400, True, False),
        ("extra.png", "image/png", png, 400, True, True),
    ]
    expected_codes = {
        "header.png": "INVALID_CREDENTIAL_IMAGE", "truncated.jpg": "INVALID_CREDENTIAL_IMAGE",
        "crc.png": "INVALID_CREDENTIAL_IMAGE", "large.png": "CREDENTIAL_IMAGE_TOO_LARGE",
        "size.png": "CREDENTIAL_FILE_TOO_LARGE", "spoof.jpg": "INVALID_CREDENTIAL_FORMAT",
        "extra.png": "INVALID_CREDENTIAL_MULTIPART",
    }
    for case in failures:
        result = upload(*case)
        if case[0] in expected_codes:
            assert result["code"] == expected_codes[case[0]], (case[0], result)
        assert count() == initial + 2, "Rejected upload changed file count"
    print(json.dumps({"normalUploads": 2, "rejectedUploads": len(failures),
                      "quarantinedDownloads": 2, "fileCountDelta": count() - initial}))


if __name__ == "__main__":
    main()
