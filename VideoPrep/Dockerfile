FROM python:3.12-slim-bookworm
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 screensaver \
    && useradd --uid 10001 --gid 10001 --no-create-home screensaver \
    && install -d -o 10001 -g 10001 /data /opt/video-prep
WORKDIR /opt/video-prep
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 SSVP_BIND=0.0.0.0
COPY source.py media.py server.py fixtures.py health.py ./
RUN chmod 0644 source.py media.py server.py fixtures.py health.py
USER 10001:10001
VOLUME ["/data"]
EXPOSE 8787
HEALTHCHECK --interval=30s --timeout=4s CMD ["python","-c","import urllib.request; urllib.request.urlopen('http://127.0.0.1:8787/readyz',timeout=3).close()"]
CMD ["python","server.py"]
