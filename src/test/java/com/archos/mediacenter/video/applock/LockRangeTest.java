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

import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class) // for org.json
@Config(sdk = 33, application = Application.class) // not CustomApplication, whose startup thread outlives the test
public class LockRangeTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");

    // 2026-12-28 is a Monday
    private static ZonedDateTime at(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(PARIS);
    }

    private static LockRange range(EnumSet<DayOfWeek> days, String from, String to) {
        return new LockRange(days, LocalTime.parse(from), LocalTime.parse(to));
    }

    private static final EnumSet<DayOfWeek> MONDAY = EnumSet.of(DayOfWeek.MONDAY);
    private static final EnumSet<DayOfWeek> EVERY_DAY = EnumSet.allOf(DayOfWeek.class);

    @Test
    public void locksFromTheStartUntilTheEnd() {
        LockRange range = range(MONDAY, "09:00", "17:00");
        assertNull(range.endIfLocked(at("2026-12-28T08:59:59")));
        assertEquals(at("2026-12-28T17:00"), range.endIfLocked(at("2026-12-28T09:00")));
        assertEquals(at("2026-12-28T17:00"), range.endIfLocked(at("2026-12-28T16:59:59")));
        assertNull(range.endIfLocked(at("2026-12-28T17:00")));
    }

    @Test
    public void locksOnlyOnItsDays() {
        assertNull(range(MONDAY, "09:00", "17:00").endIfLocked(at("2026-12-29T10:00")));
    }

    @Test
    public void aNightBelongsToTheDayItStartsOn() {
        LockRange night = range(MONDAY, "22:00", "07:00");
        assertEquals(at("2026-12-29T07:00"), night.endIfLocked(at("2026-12-28T23:00")));
        assertEquals(at("2026-12-29T07:00"), night.endIfLocked(at("2026-12-29T06:59")));
        assertNull(night.endIfLocked(at("2026-12-28T06:00")));  // Sunday's night
        assertNull(night.endIfLocked(at("2026-12-29T23:00")));  // Tuesday's night
    }

    @Test
    public void sameFromAndToIsTheWholeDay() {
        LockRange day = range(MONDAY, "08:00", "08:00");
        assertEquals(at("2026-12-29T08:00"), day.endIfLocked(at("2026-12-28T08:00")));
        assertEquals(at("2026-12-29T08:00"), day.endIfLocked(at("2026-12-29T07:59")));
        assertNull(day.endIfLocked(at("2026-12-29T08:00")));
    }

    @Test
    public void aSkippedNightStaysOpenAndTheNextOneLocks() {
        LockRange night = range(EVERY_DAY, "22:00", "07:00");
        night.skip(at("2026-12-28T23:00"));
        assertNull(night.endIfLocked(at("2026-12-28T23:00")));
        assertNull(night.endIfLocked(at("2026-12-29T06:59")));
        assertEquals(at("2026-12-30T07:00"), night.endIfLocked(at("2026-12-29T22:00")));
    }

    @Test
    public void skippingOutsideOfTheRangeDoesNothing() {
        LockRange night = range(EVERY_DAY, "22:00", "07:00");
        night.skip(at("2026-12-28T12:00"));
        assertEquals(at("2026-12-29T07:00"), night.endIfLocked(at("2026-12-28T22:00")));
    }

    @Test
    public void aWholeDaySkippedLocksAgainWhenTheNextOneStarts() {
        LockRange always = range(EVERY_DAY, "00:00", "00:00");
        always.skip(at("2026-12-28T12:00"));
        assertNull(always.endIfLocked(at("2026-12-28T23:59")));
        assertEquals(at("2026-12-30T00:00"), always.endIfLocked(at("2026-12-29T00:00")));
    }

    @Test
    public void nextStartIsTheFirstOneAfterNow() {
        LockRange range = range(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), "22:00", "07:00");
        assertEquals(at("2026-12-28T22:00"), range.nextStart(at("2026-12-28T21:00")));
        assertEquals(at("2027-01-01T22:00"), range.nextStart(at("2026-12-28T22:00")));
        assertEquals(at("2027-01-04T22:00"), range.nextStart(at("2027-01-01T23:00")));
    }

    @Test
    public void nextStartOfASingleDayIsAWeekAway() {
        assertEquals(at("2027-01-04T22:00"), range(MONDAY, "22:00", "07:00").nextStart(at("2026-12-28T22:00")));
    }

    @Test
    public void aRangeWithoutDaysNeverLocks() {
        LockRange never = range(EnumSet.noneOf(DayOfWeek.class), "00:00", "00:00");
        assertNull(never.endIfLocked(at("2026-12-28T12:00")));
        assertNull(never.nextStart(at("2026-12-28T12:00")));
    }

    // Europe/Paris goes from 02:00 to 03:00 on Sunday 2027-03-28: the night is an hour shorter
    @Test
    public void endsAtItsTimeOnTheClockWhenTheClocksChange() {
        LockRange night = range(EVERY_DAY, "22:00", "07:00");
        ZonedDateTime end = night.endIfLocked(at("2027-03-27T22:00"));
        assertEquals(at("2027-03-28T07:00"), end);
        assertEquals(8 * 3600, end.toEpochSecond() - at("2027-03-27T22:00").toEpochSecond());
    }

    @Test
    public void jsonKeepsEverything() throws JSONException {
        LockRange night = range(EnumSet.of(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), "22:15", "07:05");
        night.skip(at("2026-12-28T23:00"));
        LockRange read = LockRange.fromJson(night.toJson());
        assertEquals(EnumSet.of(DayOfWeek.SUNDAY, DayOfWeek.MONDAY), read.days);
        assertEquals(LocalTime.of(22, 15), read.from);
        assertEquals(LocalTime.of(7, 5), read.to);
        assertNull(read.endIfLocked(at("2026-12-28T23:00")));
        assertEquals(at("2027-01-04T07:05"), read.endIfLocked(at("2027-01-03T22:15")));
    }
}
