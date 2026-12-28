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

package com.archos.mediacenter.video.applock;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class) // not CustomApplication, whose startup thread outlives the test
public class AppLockTest {

    private SharedPreferences mPreferences;
    private AppLock mLock;

    @Before
    public void setUp() {
        mPreferences = RuntimeEnvironment.getApplication().getSharedPreferences("app_lock_test", Context.MODE_PRIVATE);
        mPreferences.edit().clear().commit();
        mLock = new AppLock(mPreferences);
        mLock.setTapsRequired(AppLock.MIN_TAPS);
    }

    // 2026-12-28 is a Monday
    private static ZonedDateTime at(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(ZoneId.systemDefault());
    }

    private static LockRange daily(String from, String to) {
        return new LockRange(EnumSet.allOf(DayOfWeek.class), LocalTime.parse(from), LocalTime.parse(to));
    }

    /** What is stored, as another start of the app reads it. */
    private AppLock restarted() {
        return new AppLock(mPreferences);
    }

    /** @return what the last tap returned: whether the app is open */
    private boolean tap(int times, ZonedDateTime now) {
        boolean open = false;
        for (int i = 0; i < times; i++) open = mLock.tap(now);
        return open;
    }

    @Test
    public void openWithoutAnyLock() {
        assertNull(mLock.lockedUntil(at("2026-12-28T12:00")));
        assertNull(mLock.nextLockStart(at("2026-12-28T12:00")));
    }

    @Test
    public void timedLockEndsByItself() {
        mLock.lockUntil(at("2026-12-28T13:00"));
        assertEquals(at("2026-12-28T13:00"), mLock.lockedUntil(at("2026-12-28T12:59")));
        assertNull(mLock.lockedUntil(at("2026-12-28T13:00")));
    }

    @Test
    public void everythingSurvivesARestart() {
        mLock.setTapsRequired(5000);
        mLock.setRanges(Collections.singletonList(daily("22:00", "07:00")));
        mLock.lockUntil(at("2026-12-28T13:00"));
        tap(33, at("2026-12-28T12:00"));
        mLock.save();

        AppLock restarted = restarted();
        assertEquals(5000, restarted.getTapsRequired());
        assertEquals(at("2026-12-28T13:00"), restarted.lockedUntil(at("2026-12-28T12:00")));
        assertEquals(33, restarted.getTaps(at("2026-12-28T12:30")));
        assertEquals(at("2026-12-29T07:00"), restarted.lockedUntil(at("2026-12-28T23:00")));
    }

    @Test
    public void theEndIsTheOneOfTheLastLockInForce() {
        mLock.setRanges(Arrays.asList(daily("22:00", "07:00"), daily("21:00", "23:00")));
        mLock.lockUntil(at("2026-12-28T22:30"));
        assertEquals(at("2026-12-29T07:00"), mLock.lockedUntil(at("2026-12-28T22:15")));
    }

    @Test
    public void nextLockStartIsTheFirstOfTheRanges() {
        mLock.setRanges(Arrays.asList(daily("22:00", "07:00"), daily("14:00", "15:00")));
        assertEquals(at("2026-12-28T14:00"), mLock.nextLockStart(at("2026-12-28T12:00")));
        assertEquals(at("2026-12-28T22:00"), mLock.nextLockStart(at("2026-12-28T14:00")));
    }

    @Test
    public void theLastTapOpensATimedLock() {
        mLock.lockUntil(at("2026-12-28T13:00"));
        assertFalse(tap(AppLock.MIN_TAPS - 1, at("2026-12-28T12:00")));
        assertTrue(tap(1, at("2026-12-28T12:00")));
        assertNull(mLock.lockedUntil(at("2026-12-28T12:01")));
        assertNull(restarted().lockedUntil(at("2026-12-28T12:01")));
    }

    @Test
    public void tappingThroughANightLeavesItOpenUntilTheNextOne() {
        mLock.setRanges(Collections.singletonList(daily("22:00", "07:00")));
        assertTrue(tap(AppLock.MIN_TAPS, at("2026-12-28T23:00")));
        assertNull(restarted().lockedUntil(at("2026-12-29T06:59")));
        assertEquals(at("2026-12-30T07:00"), restarted().lockedUntil(at("2026-12-29T22:00")));
        assertEquals(0, mLock.getTaps(at("2026-12-29T22:00")));
    }

    @Test
    public void tappingThroughOpensOnlyTheLocksInForce() {
        mLock.setRanges(Arrays.asList(daily("22:00", "07:00"), daily("06:00", "12:00")));
        mLock.lockUntil(at("2026-12-28T23:30"));
        assertTrue(tap(AppLock.MIN_TAPS, at("2026-12-28T23:00")));
        assertNull(mLock.lockedUntil(at("2026-12-29T05:59")));
        assertEquals(at("2026-12-29T12:00"), mLock.lockedUntil(at("2026-12-29T06:00")));
    }

    @Test
    public void theNextLockStartsFromZero() {
        mLock.setRanges(Collections.singletonList(daily("22:00", "07:00")));
        tap(50, at("2026-12-28T23:00"));
        assertEquals(50, mLock.getTaps(at("2026-12-29T06:00")));
        assertEquals(0, mLock.getTaps(at("2026-12-29T22:00")));
        assertFalse(tap(50, at("2026-12-29T22:00")));
    }

    @Test
    public void theCountGoesOnWhenOneLockTakesOverFromAnother() {
        mLock.setRanges(Arrays.asList(daily("22:00", "07:00"), daily("07:00", "09:00")));
        mLock.lockUntil(at("2026-12-28T22:30"));
        tap(50, at("2026-12-28T21:00"));
        assertEquals(50, mLock.getTaps(at("2026-12-28T23:00")));
        assertEquals(50, mLock.getTaps(at("2026-12-29T08:00")));
        assertEquals(0, mLock.getTaps(at("2026-12-29T22:00")));
    }

    @Test
    public void aScheduleWithoutAnyGapCanBeOpened() {
        mLock.setRanges(Collections.singletonList(daily("00:00", "00:00")));
        assertTrue(tap(AppLock.MIN_TAPS, at("2026-12-28T12:00")));
        assertNull(mLock.lockedUntil(at("2026-12-28T23:59")));
        assertEquals(at("2026-12-30T00:00"), mLock.lockedUntil(at("2026-12-29T00:00")));
    }

    @Test
    public void tapsAreStoredNowAndThenWithoutBeingAsked() {
        mLock.lockUntil(at("2026-12-28T13:00"));
        tap(AppLock.SAVE_EVERY, at("2026-12-28T12:00"));
        assertEquals(AppLock.SAVE_EVERY, restarted().getTaps(at("2026-12-28T12:00")));
    }

    @Test
    public void tapsRequiredStaysWithinItsBounds() {
        mLock.setTapsRequired(99);
        assertEquals(100, mLock.getTapsRequired());
        mLock.setTapsRequired(100001);
        assertEquals(100000, mLock.getTapsRequired());
    }

    @Test
    public void tellsAboutLocksAndTheirEndButNotAboutEveryTap() {
        int[] changes = { 0 };
        mLock.setOnChange(() -> changes[0]++);
        mLock.lockUntil(at("2026-12-28T13:00"));
        assertEquals(1, changes[0]);
        tap(AppLock.MIN_TAPS - 1, at("2026-12-28T12:00"));
        assertEquals(1, changes[0]);
        tap(1, at("2026-12-28T12:00"));
        assertEquals(2, changes[0]);
        mLock.setRanges(Collections.singletonList(daily("22:00", "07:00")));
        assertEquals(3, changes[0]);
    }
}
