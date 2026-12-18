export class VideoCadence {
  #visible = 0;
  #counted = new Set();

  constructor(everyPhotos = 10) {
    if (![5, 10, 20, 50].includes(everyPhotos)) throw new RangeError('unsupported cadence');
    this.everyPhotos = everyPhotos;
  }

  photoVisible(assetId, origin) {
    if (origin !== 'automatic' || this.#counted.has(assetId)) return;
    this.#counted.add(assetId);
    this.#visible = Math.min(this.everyPhotos, this.#visible + 1);
  }

  displayFinished() {
    this.#counted.clear();
    if (this.#visible < this.everyPhotos) return false;
    this.#visible = 0;
    return true;
  }
}

export function chooseSegment(durationMs, capMs, seekable, random, draw = Math.random) {
  if (!random || !seekable || !Number.isFinite(durationMs) || durationMs <= capMs) return 0;
  return Math.floor(draw() * (durationMs - capMs + 1));
}

export function videoSource(configured, photoScope, separateAlbum) {
  if (configured === 'all') return { kind: 'timeline' };
  if (configured === 'album') return separateAlbum ? { kind: 'albums', ids: [separateAlbum] } : null;
  if (configured !== 'same') return null;
  if (photoScope.kind === 'all') return { kind: 'timeline' };
  if (photoScope.kind === 'albums' && photoScope.ids.length > 0) {
    return { kind: 'albums', ids: [...new Set(photoScope.ids)] };
  }
  return null;
}

export class VideoAttempt {
  #generation = 0;
  #active = null;

  prepare(nowMs, capMs) {
    const id = ++this.#generation;
    this.#active = {
      id, capMs, elapsedMs: 0, lastProgressAt: nowMs, previous: null,
      rendered: false, paused: false
    };
    return id;
  }

  #matching(id) {
    return this.#active?.id === id ? this.#active : null;
  }

  firstFrame(id, nowMs, mediaPositionMs) {
    const attempt = this.#matching(id);
    if (!attempt || attempt.rendered || nowMs - attempt.lastProgressAt >= 5000) return false;
    attempt.rendered = true;
    attempt.lastProgressAt = nowMs;
    attempt.previous = { nowMs, mediaPositionMs, playing: true };
    return true;
  }

  setPaused(id, paused, nowMs) {
    const attempt = this.#matching(id);
    if (!attempt?.rendered || attempt.paused === paused) return;
    attempt.paused = paused;
    attempt.previous = null;
    if (!paused) attempt.lastProgressAt = nowMs;
  }

  observe(id, nowMs, mediaPositionMs, playing) {
    const attempt = this.#matching(id);
    if (!attempt?.rendered || attempt.paused) return;
    const previous = attempt.previous;
    if (previous) {
      const progress = mediaPositionMs - previous.mediaPositionMs;
      const observedInterval = Math.max(0, nowMs - previous.nowMs);
      if (progress > 0 && progress <= observedInterval + 250) {
        attempt.lastProgressAt = nowMs;
        if (playing && previous.playing) {
          attempt.elapsedMs += Math.min(progress, observedInterval);
        }
      }
    }
    attempt.previous = { nowMs, mediaPositionMs, playing };
  }

  state(id, nowMs) {
    const attempt = this.#matching(id);
    if (!attempt) return 'stale';
    if (attempt.elapsedMs >= attempt.capMs) return 'cap';
    if (!attempt.paused && nowMs - attempt.lastProgressAt >= 5000) {
      return attempt.rendered ? 'stalled' : 'prepare-timeout';
    }
    return attempt.paused ? 'paused' : attempt.rendered ? 'playing' : 'preparing';
  }

  elapsed(id) {
    return this.#matching(id)?.elapsedMs ?? null;
  }

  end(id) {
    if (this.#matching(id)) this.#active = null;
  }
}
