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
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.NumberPicker;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;

import com.archos.mediacenter.video.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, qualifiers = "en-rUS")
public class AppLockSettingsActivityTest {

    private static final LockRange WEEK_NIGHTS = new LockRange(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
            LocalTime.of(22, 0), LocalTime.of(7, 0));

    private AppLock mLock;
    private PreferenceFragmentCompat mFragment;

    @Before
    public void setUp() {
        Settings.System.putString(RuntimeEnvironment.getApplication().getContentResolver(), Settings.System.TIME_12_24, "24");
        mLock = AppLock.get(RuntimeEnvironment.getApplication());
        reset();
    }

    @After
    public void reset() {
        mLock.setRanges(Collections.emptyList());
        mLock.setTapsRequired(AppLock.MIN_TAPS);
        mLock.lockUntil(ZonedDateTime.now().minusSeconds(1));
    }

    private void open() {
        AppLockSettingsActivity activity = Robolectric.buildActivity(AppLockSettingsActivity.class).setup().get();
        mFragment = (PreferenceFragmentCompat) activity.getSupportFragmentManager().findFragmentById(android.R.id.content);
    }

    private static Preference find(PreferenceGroup group, String title) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (title.contentEquals(preference.getTitle())) return preference;
            Preference inside = preference instanceof PreferenceGroup ? find((PreferenceGroup) preference, title) : null;
            if (inside != null) return inside;
        }
        return null;
    }

    private Preference find(String title) {
        return find(mFragment.getPreferenceScreen(), title);
    }

    private static AlertDialog dialog() {
        shadowOf(Looper.getMainLooper()).idle();
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing());
        return (AlertDialog) dialog;
    }

    private static Button button(int which) {
        return dialog().getButton(which);
    }

    private static void press(int which) {
        button(which).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static CompoundButton dayBox(int index) {
        return (CompoundButton) ((android.view.ViewGroup) dialog().findViewById(R.id.app_lock_days)).getChildAt(index);
    }

    @Test
    public void showsTheRanges() {
        mLock.setRanges(Collections.singletonList(WEEK_NIGHTS));
        open();
        assertEquals("22:00 to 07:00", find("Mon to Fri").getSummary());
    }

    @Test
    public void tapsAreRefusedOutsideOfTheirBounds() {
        open();
        find("Taps to unlock").performClick();
        EditText field = dialog().findViewById(R.id.app_lock_taps_field);
        field.setText("99");
        assertFalse(button(DialogInterface.BUTTON_POSITIVE).isEnabled());
        field.setText("100001");
        assertFalse(button(DialogInterface.BUTTON_POSITIVE).isEnabled());
        field.setText("2500");
        press(DialogInterface.BUTTON_POSITIVE);
        assertEquals(2500, mLock.getTapsRequired());
        assertEquals("2,500", find("Taps to unlock").getSummary());
    }

    @Test
    public void lockNowAsksBeforeItLocks() {
        open();
        find("Lock now…").performClick();
        ((NumberPicker) dialog().findViewById(R.id.app_lock_hours)).setValue(2);
        press(DialogInterface.BUTTON_POSITIVE);
        String message = ((TextView) dialog().findViewById(android.R.id.message)).getText().toString();
        assertTrue(message, message.endsWith("Unlocking it early takes 100 taps."));
        assertNull(mLock.lockedUntil(ZonedDateTime.now()));
        press(DialogInterface.BUTTON_POSITIVE);
        ZonedDateTime now = ZonedDateTime.now();
        assertEquals(120, Duration.between(now, mLock.lockedUntil(now)).plusSeconds(30).toMinutes());
    }

    @Test
    public void aNewRangeNeedsADay() {
        open();
        find("Add a time range…").performClick();
        assertFalse(button(DialogInterface.BUTTON_POSITIVE).isEnabled());
        dayBox(0).performClick();
        assertTrue(button(DialogInterface.BUTTON_POSITIVE).isEnabled());
    }

    @Test
    public void aRangeThatCoversNowAsksBeforeItLocks() {
        LocalTime from = LocalTime.now().minusMinutes(5).withSecond(0).withNano(0);
        LockRange allDay = new LockRange(EnumSet.allOf(DayOfWeek.class), from, from);
        allDay.skip(ZonedDateTime.now()); // or the settings would not be open
        mLock.setRanges(Collections.singletonList(allDay));
        open();
        find("Every day").performClick();
        press(DialogInterface.BUTTON_POSITIVE);
        assertNull(mLock.lockedUntil(ZonedDateTime.now()));
        press(DialogInterface.BUTTON_NEGATIVE);
        assertNull(mLock.lockedUntil(ZonedDateTime.now()));
        find("Every day").performClick();
        press(DialogInterface.BUTTON_POSITIVE);
        press(DialogInterface.BUTTON_POSITIVE);
        assertTrue(mLock.lockedUntil(ZonedDateTime.now()) != null);
    }

    @Test
    public void aRangeIsDeleted() {
        LockRange weekend = new LockRange(EnumSet.of(DayOfWeek.SATURDAY), LocalTime.of(1, 0), LocalTime.of(1, 1));
        mLock.setRanges(Arrays.asList(WEEK_NIGHTS, weekend));
        open();
        find("Sat").performClick();
        press(DialogInterface.BUTTON_NEUTRAL);
        assertEquals(Collections.singletonList(WEEK_NIGHTS), mLock.getRanges());
        assertNull(find("Sat"));
    }
}
