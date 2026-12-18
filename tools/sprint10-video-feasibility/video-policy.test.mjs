import test from 'node:test';
import assert from 'node:assert/strict';
import { VideoCadence, VideoAttempt, chooseSegment, videoSource } from './video-policy.mjs';

function display(cadence, origin, ...ids) {
  for (const id of ids) cadence.photoVisible(id, origin);
  return cadence.displayFinished();
}

test('cadence counts a dual display and consumes a threshold only after it finishes', () => {
  const cadence = new VideoCadence(5);
  for (const id of ['a', 'b', 'c', 'd']) assert.equal(display(cadence, 'automatic', id), false);
  assert.equal(display(cadence, 'automatic', 'e', 'f'), true);
  assert.equal(display(cadence, 'automatic', 'g'), false);
});

test('duplicate callbacks and manual, fallback, preload and error paths do not consume cadence', () => {
  const cadence = new VideoCadence(5);
  for (const origin of ['manual', 'replay', 'fallback', 'preload', 'error']) {
    assert.equal(display(cadence, origin, 'a', 'b'), false);
  }
  assert.equal(display(cadence, 'automatic', 'a', 'a', 'b'), false);
  assert.equal(display(cadence, 'automatic', 'c', 'd'), false);
  assert.equal(display(cadence, 'automatic', 'e'), true);
});

test('bad duration, short clip, beginning, or unseekable input starts at zero', () => {
  for (const args of [
    [undefined, 15, true, true], [10, 15, true, true], [50, 15, false, true], [50, 15, true, false]
  ]) assert.equal(chooseSegment(...args), 0);
});

test('random valid starts include zero and the last start', () => {
  assert.equal(chooseSegment(120_000, 15_000, true, true, () => 0), 0);
  assert.equal(chooseSegment(120_000, 15_000, true, true, () => 0.9999999), 105_000);
});

test('current album scope stays in its existing set and independent override is explicit', () => {
  const albums = { kind: 'albums', ids: ['a', 'b', 'a'] };
  assert.deepEqual(videoSource('same', albums), { kind: 'albums', ids: ['a', 'b'] });
  assert.deepEqual(videoSource('album', albums, 'video'), { kind: 'albums', ids: ['video'] });
  assert.deepEqual(videoSource('all', albums), { kind: 'timeline' });
});

test('unknown People, empty album and invalid scope fall back without widening', () => {
  assert.equal(videoSource('same', { kind: 'people' }), null);
  assert.equal(videoSource('same', { kind: 'albums', ids: [] }), null);
  assert.equal(videoSource('album', { kind: 'all' }), null);
  assert.equal(videoSource('invalid', { kind: 'all' }), null);
});

test('preparing or stale first frames cannot start an expired clip', () => {
  const clip = new VideoAttempt();
  const id = clip.prepare(100, 15_000);
  assert.equal(clip.state(id, 5099), 'preparing');
  assert.equal(clip.state(id, 5100), 'prepare-timeout');
  assert.equal(clip.firstFrame(id, 5100, 0), false);
});

test('clip elapsed starts with first rendered frame and respects exact cap', () => {
  const clip = new VideoAttempt();
  const id = clip.prepare(0, 5000);
  assert.equal(clip.firstFrame(id, 4400, 6000), true);
  for (let step = 1; step <= 5; step += 1) clip.observe(id, 4400 + step * 1000, 6000 + step * 1000, true);
  assert.equal(clip.elapsed(id), 5000);
  assert.equal(clip.state(id, 9400), 'cap');
});

test('pause suspends clock and stall deadline, and resume starts a fresh observation', () => {
  const clip = new VideoAttempt();
  const id = clip.prepare(0, 15_000);
  clip.firstFrame(id, 100, 0);
  clip.observe(id, 1100, 1000, true);
  clip.setPaused(id, true, 1100);
  clip.observe(id, 7100, 1000, false);
  assert.equal(clip.state(id, 7100), 'paused');
  assert.equal(clip.elapsed(id), 1000);
  clip.setPaused(id, false, 7100);
  clip.observe(id, 7100, 1000, true);
  clip.observe(id, 8100, 2000, true);
  assert.equal(clip.elapsed(id), 2000);
});

test('buffering and seek jumps do not create elapsed playing time', () => {
  const clip = new VideoAttempt();
  const id = clip.prepare(0, 15_000);
  clip.firstFrame(id, 100, 0);
  clip.observe(id, 1100, 1000, true);
  clip.observe(id, 1200, 1000, false);
  clip.observe(id, 2200, 1000, false);
  clip.observe(id, 2300, 1000, true);
  clip.observe(id, 2400, 9000, true);
  assert.equal(clip.elapsed(id), 1000);
});

test('a running clip with no progress has a bounded stall', () => {
  const clip = new VideoAttempt();
  const id = clip.prepare(0, 15_000);
  clip.firstFrame(id, 300, 0);
  clip.observe(id, 1300, 1000, true);
  clip.observe(id, 5000, 1000, false);
  assert.equal(clip.state(id, 6299), 'playing');
  assert.equal(clip.state(id, 6300), 'stalled');
});

test('skip or natural end invalidates a generation without affecting its successor', () => {
  const clip = new VideoAttempt();
  const first = clip.prepare(0, 5000);
  clip.end(first);
  const second = clip.prepare(100, 5000);
  assert.equal(clip.firstFrame(first, 200, 500), false);
  clip.end(first);
  assert.equal(clip.firstFrame(second, 200, 0), true);
  clip.end(second);
  assert.equal(clip.state(second, 300), 'stale');
});
