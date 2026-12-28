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
import android.provider.Settings;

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
import java.util.EnumSet;

import static java.time.DayOfWeek.FRIDAY;
import static java.time.DayOfWeek.MONDAY;
import static java.time.DayOfWeek.SATURDAY;
import static java.time.DayOfWeek.SUNDAY;
import static java.time.DayOfWeek.THURSDAY;
import static java.time.DayOfWeek.TUESDAY;
import static java.time.DayOfWeek.WEDNESDAY;
import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class, qualifiers = "en-rUS")
public class LockTextsTest {

    private Context mContext;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        Settings.System.putString(mContext.getContentResolver(), Settings.System.TIME_12_24, "24");
    }

    private String days(DayOfWeek first, DayOfWeek... rest) {
        return LockTexts.days(mContext, EnumSet.of(first, rest), SUNDAY);
    }

    @Test
    public void daysInARowAreShortened() {
        assertEquals("Sun to Thu", days(SUNDAY, MONDAY, TUESDAY, WEDNESDAY, THURSDAY));
        assertEquals("Mon to Fri", days(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY));
    }

    @Test
    public void otherDaysAreListedFromTheFirstDayOfTheWeek() {
        assertEquals("Fri, Sat", days(FRIDAY, SATURDAY));
        assertEquals("Sun, Tue, Thu to Sat", days(SATURDAY, FRIDAY, THURSDAY, TUESDAY, SUNDAY));
    }

    @Test
    public void allDaysAreEveryDay() {
        assertEquals("Every day", LockTexts.days(mContext, EnumSet.allOf(DayOfWeek.class), SUNDAY));
    }

    @Test
    public void timesFollowTheClockOfTheDevice() {
        assertEquals("22:00 to 07:05", LockTexts.times(mContext,
                new LockRange(EnumSet.of(MONDAY), LocalTime.of(22, 0), LocalTime.of(7, 5))));
    }

    @Test
    public void theEndHasItsDayWhenItIsNotToday() {
        ZonedDateTime now = LocalDateTime.parse("2026-12-28T12:00").atZone(ZoneId.systemDefault());
        assertEquals("17:00", LockTexts.end(mContext, now, now.withHour(17)));
        assertEquals("Tue, Dec 29, 07:00", LockTexts.end(mContext, now, now.plusDays(1).withHour(7)).replace(" at", ","));
    }

    @Test
    public void numbersAreGrouped() {
        assertEquals("100,000", LockTexts.number(100000));
    }
}
