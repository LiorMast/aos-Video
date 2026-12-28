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

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class) // not CustomApplication, whose own guard would answer too
public class AppLockGuardTest {

    private ZonedDateTime mNow = LocalDateTime.parse("2026-12-28T12:00").atZone(ZoneId.systemDefault());
    private AppLock mLock;

    @Before
    public void setUp() {
        Application application = RuntimeEnvironment.getApplication();
        mLock = new AppLock(application.getSharedPreferences("app_lock_guard_test", Context.MODE_PRIVATE));
        new AppLockGuard(application, mLock, () -> mNow);
    }

    private static Activity show() {
        return Robolectric.buildActivity(Activity.class).setup().get();
    }

    private static void assertLockScreenStarted(Activity from) {
        Intent started = shadowOf(from).getNextStartedActivity();
        assertNotNull(started);
        assertEquals(AppLockActivity.class.getName(), started.getComponent().getClassName());
        assertNull(shadowOf(from).getNextStartedActivity());
    }

    @Test
    public void anActivityShownWhileLockedIsCovered() {
        mLock.lockUntil(mNow.plusHours(1));
        assertLockScreenStarted(show());
    }

    @Test
    public void anActivityShownWhileOpenIsNot() {
        assertNull(shadowOf(show()).getNextStartedActivity());
    }

    @Test
    public void lockingCoversTheActivityOnScreen() {
        Activity activity = show();
        mLock.lockUntil(mNow.plusHours(1));
        assertLockScreenStarted(activity);
    }

    @Test
    public void theScheduleCoversTheActivityOnScreenWhenItsTimeComes() {
        Activity activity = show();
        mLock.setRanges(Collections.singletonList(
                new LockRange(EnumSet.allOf(DayOfWeek.class), LocalTime.of(14, 0), LocalTime.of(15, 0))));
        mNow = mNow.plusMinutes(119);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(119));
        assertNull(shadowOf(activity).getNextStartedActivity());
        mNow = mNow.plusMinutes(1).plusSeconds(1);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
        assertLockScreenStarted(activity);
    }

    @Test
    public void aStoppedActivityIsLeftAloneUntilItShowsAgain() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().pause().stop().get();
        mLock.lockUntil(mNow.plusHours(1));
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    @Test
    public void aPictureInPictureWindowIsClosed() {
        Activity activity = show();
        activity.enterPictureInPictureMode();
        assertTrue(activity.isInPictureInPictureMode());
        assertFalse(activity.isFinishing());
        mLock.lockUntil(mNow.plusHours(1));
        assertTrue(activity.isFinishing());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }
}
