#!/usr/bin/env python3
"""Holt die Lizenztexte der Bibliotheken in der PC-App (docs/DESKTOP.md, Abschnitt „Windows-Paket“).

Nach einem Wechsel von libsignal, FFmpeg, Skiko, Concentus oder whisper.cpp die Fassungen unten anpassen und neu laufen lassen:
    python3 tools/lizenzen.py
Die Bestandteile von FFmpeg stehen in ffmpeg/cppbuild.sh der javacpp-presets, die von Skia in DEPS im gleichnamigen
Repo, die von whisper.cpp unter examples/ (whisper-server).
"""
import pathlib
import urllib.request

ORT = pathlib.Path(__file__).parent.parent / "desktop/paket-ressourcen/common/lizenzen"
ROH = "https://raw.githubusercontent.com/"
NVIDIA = ROH + "FFmpeg/nv-codec-headers/n13.1.15.0/include/ffnvcodec/"
SPDX = ROH + "spdx/license-list-data/v3.27.0/text/"

LIBSIGNAL = "v0.109.1"

DATEIEN = {
    "libsignal-hinweise-jni.md": ROH + f"signalapp/libsignal/{LIBSIGNAL}/acknowledgments/acknowledgments-android.md",
    "libsignal-hinweise-desktop.md": ROH + f"signalapp/libsignal/{LIBSIGNAL}/acknowledgments/acknowledgments-desktop.md",
    "AGPL-3.0.txt": ROH + f"signalapp/libsignal/{LIBSIGNAL}/LICENSE",
    "Apache-2.0.txt": SPDX + "Apache-2.0.txt",
    "LGPL-3.0.txt": SPDX + "LGPL-3.0-only.txt",
    "GPL-3.0.txt": SPDX + "GPL-3.0-only.txt",
}

# (Name, wo es steckt, Quelle des Lizenztexts)
TEILE = [
    ("Concentus 1.0.2 (Opus)", "Sprachnachrichten", ROH + "lostromb/concentus/master/LICENSE"),
    ("Public Suffix List", "in OkHttp", SPDX + "MPL-2.0.txt"),
    ("Skia m156", "in Skiko", ROH + "google/skia/chrome/m156/LICENSE"),
    ("ICU", "in Skiko", ROH + "unicode-org/icu/main/LICENSE"),
    ("Expat", "in Skiko", ROH + "libexpat/libexpat/master/COPYING"),
    ("libjpeg-turbo", "in Skiko", ROH + "libjpeg-turbo/libjpeg-turbo/main/LICENSE.md"),
    ("libjpeg-turbo, Lizenz der Independent JPEG Group", "in Skiko", ROH + "libjpeg-turbo/libjpeg-turbo/main/README.ijg"),
    ("libpng 1.6.56", "in Skiko", ROH + "pnggroup/libpng/v1.6.56/LICENSE"),
    ("Wuffs", "in Skiko", ROH + "google/wuffs/main/LICENSE"),
    ("zlib 1.3.2", "in Skiko und FFmpeg", ROH + "madler/zlib/v1.3.2/LICENSE"),
    ("HarfBuzz 14.3.0", "in Skiko und FFmpeg", ROH + "harfbuzz/harfbuzz/14.3.0/COPYING"),
    ("FreeType 2.14.3", "in Skiko und FFmpeg", ROH + "freetype/freetype/VER-2-14-3/docs/FTL.TXT"),
    ("libwebp 1.6.0", "in Skiko und FFmpeg", ROH + "webmproject/libwebp/v1.6.0/COPYING"),
    ("SPIRV-Cross", "in Skiko", ROH + "KhronosGroup/SPIRV-Cross/b8fcf307f1f347089e3c46eb4451d27f32ebc8d3/LICENSE"),
    ("D3D12 Memory Allocator", "in Skiko", ROH + "GPUOpen-LibrariesAndSDKs/D3D12MemoryAllocator/169895d529dfce00390a20e69c2f516066fe7a3b/LICENSE.txt"),
    ("LAME 3.100", "in FFmpeg", SPDX + "LGPL-2.0-or-later.txt"),
    ("Speex 1.2.1", "in FFmpeg", ROH + "xiph/speex/Speex-1.2.1/COPYING"),
    ("Opus 1.3.1", "in FFmpeg", ROH + "xiph/opus/v1.3.1/COPYING"),
    ("OpenSSL 3.5.7", "in FFmpeg", ROH + "openssl/openssl/openssl-3.5.7/LICENSE.txt"),
    ("OpenH264 2.6.0", "in FFmpeg", ROH + "cisco/openh264/v2.6.0/LICENSE"),
    ("libvpx 1.16.0", "in FFmpeg", ROH + "webmproject/libvpx/v1.16.0/LICENSE"),
    ("libxml2 2.9.12", "in FFmpeg", ROH + "GNOME/libxml2/v2.9.12/Copyright"),
    ("SRT 1.5.6", "in FFmpeg", ROH + "Haivision/srt/v1.5.6/LICENSE"),
    ("libaom 3.14.1", "in FFmpeg", ROH + "m-ab-s/aom/master/LICENSE"),
    ("SVT-AV1 4.2.0", "in FFmpeg", ROH + "AOMediaCodec/SVT-AV1/master/LICENSE.md"),
    ("zimg 3.0.6", "in FFmpeg", ROH + "sekrit-twc/zimg/release-3.0.6/COPYING"),
    ("mfx_dispatch 1.35.1", "in FFmpeg", ROH + "lu-zero/mfx_dispatch/1.35.1/LICENSE"),
    ("OpenCORE AMR 0.1.6", "in FFmpeg", ROH + "BelledonneCommunications/opencore-amr/master/LICENSE"),
    ("vo-amrwbenc 0.1.3", "in FFmpeg", ROH + "mstorsjo/vo-amrwbenc/v0.1.3/COPYING"),
    ("nv-codec-headers 13.1.15.0, NVENC", "in FFmpeg", NVIDIA + "nvEncodeAPI.h"),
    ("nv-codec-headers 13.1.15.0, Laden der Treiber", "in FFmpeg", NVIDIA + "dynlink_loader.h"),
    ("winpthreads (MinGW-w64)", "bei FFmpeg", ROH + "mingw-w64/mingw-w64/master/mingw-w64-libraries/winpthreads/COPYING"),
    ("cpp-httplib", "in whisper.cpp", ROH + "yhirose/cpp-httplib/master/LICENSE"),
    ("JSON for Modern C++ 3.11.2", "in whisper.cpp", ROH + "nlohmann/json/v3.11.2/LICENSE.MIT"),
]


def holen(url: str) -> str:
    with urllib.request.urlopen(url, timeout=30) as antwort:
        text = antwort.read().decode("utf-8", errors="replace").replace("\r\n", "\n")
    if url.endswith(".h"):
        # Kein eigener Lizenztext im Repo, er steht als erster Kommentar in der Datei.
        text = text[text.index("/*") : text.index("*/") + 2]
    return "\n".join(z.rstrip() for z in text.split("\n")).strip() + "\n"


def main() -> None:
    fehlt = []
    for name, url in DATEIEN.items():
        try:
            (ORT / name).write_text(holen(url), encoding="utf-8")
        except OSError as fehler:
            fehlt.append(f"{name}: {url} ({fehler})")
    aus = ["# Lizenztexte der Bestandteile", "", "Erzeugt von `tools/lizenzen.py`. Überblick: `LIESMICH.md`.", ""]
    for name, wo, url in TEILE:
        try:
            aus += [f"## {name} ({wo})", "", "```", holen(url).rstrip().replace("```", "'''"), "```", ""]
        except OSError as fehler:
            fehlt.append(f"{name}: {url} ({fehler})")
    if fehlt:
        raise SystemExit("Nicht geholt:\n" + "\n".join(fehlt))
    (ORT / "bestandteile.md").write_text("\n".join(aus), encoding="utf-8")


if __name__ == "__main__":
    main()
