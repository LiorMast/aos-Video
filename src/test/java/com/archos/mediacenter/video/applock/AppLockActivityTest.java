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
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import com.archos.mediacenter.video.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.time.ZonedDateTime;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class AppLockActivityTest {

    private AppLock mLock;
    private ActivityController<AppLockActivity> mController;

    @Before
    public void setUp() {
        mLock = AppLock.get(RuntimeEnvironment.getApplication());
        mLock.setRanges(Collections.emptyList());
        mLock.setTapsRequired(AppLock.MIN_TAPS);
        mLock.lockUntil(ZonedDateTime.now().plusHours(1));
        mController = Robolectric.buildActivity(AppLockActivity.class).setup();
    }

    @After
    public void tearDown() {
        for (int i = 0; i < AppLock.MIN_TAPS; i++) mLock.tap(ZonedDateTime.now());
    }

    private void tap(int times) {
        View button = mController.get().findViewById(R.id.app_lock_button);
        for (int i = 0; i < times; i++) button.performClick();
    }

    private String text(int id) {
        return ((TextView) mController.get().findViewById(id)).getText().toString();
    }

    @Test
    public void showsTheTapsLeft() {
        assertEquals("100\ntaps left", text(R.id.app_lock_button));
        tap(1);
        assertEquals("99\ntaps left", text(R.id.app_lock_button));
        assertEquals("1 of 100", text(R.id.app_lock_progress_text));
        tap(98);
        assertEquals("1\ntap left", text(R.id.app_lock_button));
    }

    @Test
    public void theLastTapClosesIt() {
        tap(99);
        assertFalse(mController.get().isFinishing());
        tap(1);
        assertTrue(mController.get().isFinishing());
        assertNull(mLock.lockedUntil(ZonedDateTime.now()));
    }

    @Test
    public void backLeavesTheAppLocked() {
        mController.get().getOnBackPressedDispatcher().onBackPressed();
        assertFalse(mController.get().isFinishing());
    }

    @Test
    public void closesWhenItShowsAfterTheEnd() {
        mController.pause();
        mLock.lockUntil(ZonedDateTime.now().minusSeconds(1));
        mController.resume();
        assertTrue(mController.get().isFinishing());
    }

    @Test
    public void closesByItselfAtTheEnd() throws InterruptedException {
        mController.pause();
        mLock.lockUntil(ZonedDateTime.now().plusSeconds(1));
        mController.resume();
        assertFalse(mController.get().isFinishing());
        Thread.sleep(1100);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
        assertTrue(mController.get().isFinishing());
    }
}
