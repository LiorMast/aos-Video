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
 * Decides when a playback counts as one watch of the video, for its watch count: every playback the
 * user starts (Play or Resume, from the beginning or not) counts once, as soon as the video plays. One
 * that starts by itself, the next video of a playlist or folder or a repeat, does not. Pausing and
 * playing again, or coming back to the player, is the same playback and adds nothing.
 *
 * {@link #reset} starts a new playback.
 */
final class WatchCountTracker {

    private boolean mUserStarted;
    private boolean mPlayed;
    private boolean mCounted;

    /**
     * A new playback, not played yet.
     * @param userStarted true if the user started it, false if it followed the previous video by itself
     */
    void reset(boolean userStarted) {
        mUserStarted = userStarted;
        mPlayed = false;
        mCounted = false;
    }

    /** The video is playing. */
    void onPlaying() {
        mPlayed = true;
    }

    /** @return true once this playback is worth a watch, and not again after {@link #markCounted} */
    boolean shouldCount() {
        return mUserStarted && mPlayed && !mCounted;
    }

    void markCounted() {
        mCounted = true;
    }
}
