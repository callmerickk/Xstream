#!/bin/bash
# 0.9.2: tools the hub uses to read attachments (zip, pdf, media length).
export DEBIAN_FRONTEND=noninteractive
command -v unzip >/dev/null && command -v pdftotext >/dev/null && command -v ffprobe >/dev/null && exit 0
apt-get update -qq || true
apt-get install -y -qq unzip poppler-utils xz-utils bzip2 ffmpeg >/dev/null 2>&1 || apt-get install -y -qq unzip poppler-utils >/dev/null 2>&1
exit 0
