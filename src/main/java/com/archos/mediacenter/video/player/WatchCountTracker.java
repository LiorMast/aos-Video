// Copyright 2026 Courville Software
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.player;

/**
 * Decides when a playback counts as one watch of the video, for its watch count.
 *
 * A video longer than a minute (or of unknown duration) counts once it has been played for more than a
 * minute. That is time spent playing, not the position reached: resuming late in a video and stopping
 * at once is not a watch, and seeking adds no time. A video of a minute or less counts once it was
 * played to 90% of its duration, or to its end.
 *
 * A playback counts at most once; {@link #reset} starts a new one. The time is passed in so the rule can
 * be unit tested; it only has to be monotonic (SystemClock.elapsedRealtime).
 */
final class WatchCountTracker {

    static final long MIN_PLAYED_MS = 60_000;
    static final long SHORT_VIDEO_MS = 60_000;
    static final double SHORT_VIDEO_FRACTION = 0.9;

    private static final long NOT_PLAYING = -1;

    private long mPlayedMs;
    private long mPlayingSinceMs = NOT_PLAYING;
    private boolean mCounted;

    /** A new playback: nothing played yet, and it can be counted again. */
    void reset() {
        mPlayedMs = 0;
        mPlayingSinceMs = NOT_PLAYING;
        mCounted = false;
    }

    void onPlaying(long nowMs) {
        if (mPlayingSinceMs == NOT_PLAYING) mPlayingSinceMs = nowMs;
    }

    void onPaused(long nowMs) {
        if (mPlayingSinceMs == NOT_PLAYING) return;
        mPlayedMs += Math.max(0, nowMs - mPlayingSinceMs);
        mPlayingSinceMs = NOT_PLAYING;
    }

    /** @return the time spent playing so far, the stretch in progress included */
    long playedMs(long nowMs) {
        return mPlayingSinceMs == NOT_PLAYING ? mPlayedMs : mPlayedMs + Math.max(0, nowMs - mPlayingSinceMs);
    }

    /**
     * @param durationMs duration of the video, 0 or less if unknown
     * @param positionMs where the playback is, negative if unknown
     * @param completed the playback reached the end of the video
     * @return true once this playback is worth a watch, and not again after {@link #markCounted}
     */
    boolean shouldCount(int durationMs, int positionMs, boolean completed, long nowMs) {
        if (mCounted) return false;
        if (durationMs > 0 && durationMs <= SHORT_VIDEO_MS) {
            return completed || positionMs >= durationMs * SHORT_VIDEO_FRACTION;
        }
        return playedMs(nowMs) > MIN_PLAYED_MS;
    }

    void markCounted() {
        mCounted = true;
    }
}
