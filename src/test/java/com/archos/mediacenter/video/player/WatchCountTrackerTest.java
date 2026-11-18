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

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WatchCountTrackerTest {

    private static final int TWO_HOURS = 2 * 60 * 60 * 1000;

    private WatchCountTracker mTracker;

    @Before
    public void setUp() {
        mTracker = new WatchCountTracker();
    }

    @Test
    public void aLongVideoCountsOnceItWasPlayedForMoreThanAMinute() {
        mTracker.onPlaying(1_000);
        assertFalse(mTracker.shouldCount(TWO_HOURS, 30_000, false, 31_000));
        assertFalse("a minute exactly is not more than a minute", mTracker.shouldCount(TWO_HOURS, 60_000, false, 61_000));
        assertTrue(mTracker.shouldCount(TWO_HOURS, 60_001, false, 61_001));
    }

    @Test
    public void timeSpentPausedIsNotPlayedTime() {
        mTracker.onPlaying(0);
        mTracker.onPaused(40_000);
        // paused for ten minutes
        mTracker.onPlaying(640_000);
        assertFalse(mTracker.shouldCount(TWO_HOURS, 50_000, false, 650_000));
        assertEquals(50_000, mTracker.playedMs(650_000));
        assertTrue(mTracker.shouldCount(TWO_HOURS, 65_000, false, 665_000));
    }

    @Test
    public void playedTimeOfSeveralStretchesAdds() {
        mTracker.onPlaying(0);
        mTracker.onPaused(30_000);
        mTracker.onPlaying(100_000);
        mTracker.onPaused(125_000);
        assertEquals(55_000, mTracker.playedMs(200_000));
        assertFalse(mTracker.shouldCount(TWO_HOURS, 55_000, false, 200_000));
        mTracker.onPlaying(200_000);
        assertTrue(mTracker.shouldCount(TWO_HOURS, 61_000, false, 206_000));
    }

    @Test
    public void resumingLateInTheVideoAndStoppingAtOnceIsNotAWatch() {
        // the position is far past a minute, but only twenty seconds were played
        mTracker.onPlaying(0);
        mTracker.onPaused(20_000);
        assertFalse(mTracker.shouldCount(TWO_HOURS, TWO_HOURS - 30_000, false, 20_000));
    }

    @Test
    public void seekingAddsNoPlayedTime() {
        mTracker.onPlaying(0);
        // jumps to the end after ten seconds: the position says nothing about the time played
        assertFalse(mTracker.shouldCount(TWO_HOURS, TWO_HOURS, false, 10_000));
    }

    @Test
    public void aVideoOfUnknownDurationCountsByPlayedTime() {
        mTracker.onPlaying(0);
        assertFalse(mTracker.shouldCount(0, 10_000, false, 30_000));
        assertTrue(mTracker.shouldCount(0, 70_000, false, 70_000));
        assertTrue(mTracker.shouldCount(-1, -1, false, 70_000));
    }

    @Test
    public void aShortVideoCountsAtNinetyPercent() {
        mTracker.onPlaying(0);
        assertFalse(mTracker.shouldCount(30_000, 26_999, false, 27_000));
        assertTrue(mTracker.shouldCount(30_000, 27_000, false, 27_000));
    }

    @Test
    public void aShortVideoPlayedForAMinuteWithoutReachingNinetyPercentDoesNotCount() {
        // looped on its first seconds, say
        mTracker.onPlaying(0);
        assertFalse(mTracker.shouldCount(30_000, 5_000, false, 120_000));
    }

    @Test
    public void aShortVideoCountsWhenItCompleted() {
        assertTrue(mTracker.shouldCount(10_000, -2, true, 10_000));
    }

    @Test
    public void aVideoOfExactlyAMinuteIsShort() {
        assertFalse(mTracker.shouldCount(60_000, 53_999, false, 54_000));
        assertTrue(mTracker.shouldCount(60_000, 54_000, false, 54_000));
        // a video just over a minute follows the played time rule instead
        assertFalse(mTracker.shouldCount(60_001, 60_001, false, 1_000));
    }

    @Test
    public void aPlaybackCountsOnlyOnce() {
        mTracker.onPlaying(0);
        assertTrue(mTracker.shouldCount(TWO_HOURS, 70_000, false, 70_000));
        mTracker.markCounted();
        assertFalse(mTracker.shouldCount(TWO_HOURS, 80_000, false, 80_000));
        assertFalse(mTracker.shouldCount(TWO_HOURS, TWO_HOURS, true, 7_200_000));
    }

    @Test
    public void resetStartsANewPlayback() {
        mTracker.onPlaying(0);
        mTracker.markCounted();
        mTracker.reset();
        assertEquals(0, mTracker.playedMs(500_000));
        assertFalse(mTracker.shouldCount(TWO_HOURS, 10_000, false, 500_000));
        mTracker.onPlaying(500_000);
        assertTrue(mTracker.shouldCount(TWO_HOURS, 70_000, false, 570_000));
    }

    @Test
    public void pausingWhenNotPlayingOrPlayingTwiceChangesNothing() {
        mTracker.onPaused(5_000);
        assertEquals(0, mTracker.playedMs(5_000));
        mTracker.onPlaying(10_000);
        mTracker.onPlaying(20_000); // already playing: the stretch keeps its start
        assertEquals(20_000, mTracker.playedMs(30_000));
    }

    @Test
    public void aClockGoingBackwardsNeverRemovesPlayedTime() {
        mTracker.onPlaying(10_000);
        mTracker.onPaused(5_000);
        assertEquals(0, mTracker.playedMs(5_000));
    }
}
