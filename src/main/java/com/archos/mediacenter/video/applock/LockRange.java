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

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.Set;

/**
 * A time range of the lock schedule: from a time to another on some days of the week. A range that
 * ends at or before the time it starts at ends on the next day, and belongs to the day it starts on.
 */
final class LockRange {

    private static final String DAYS = "days";
    private static final String FROM = "from";
    private static final String TO = "to";
    private static final String SKIPPED_UNTIL = "skipped_until";

    final Set<DayOfWeek> days;
    final LocalTime from;
    final LocalTime to;
    // the end of the time the user tapped through, during which the range doesn't lock
    private Instant mSkippedUntil = Instant.EPOCH;

    LockRange(Set<DayOfWeek> days, LocalTime from, LocalTime to) {
        this.days = days;
        this.from = from;
        this.to = to;
    }

    /** @return when the range stops locking, or null if it doesn't lock now */
    ZonedDateTime endIfLocked(ZonedDateTime now) {
        return now.toInstant().isBefore(mSkippedUntil) ? null : endIfCovered(now);
    }

    private ZonedDateTime endIfCovered(ZonedDateTime now) {
        LocalDate today = now.toLocalDate();
        for (LocalDate day : new LocalDate[] { today, today.minusDays(1) }) {
            if (!days.contains(day.getDayOfWeek())) continue;
            ZonedDateTime end = day.plusDays(to.isAfter(from) ? 0 : 1).atTime(to).atZone(now.getZone());
            if (!now.isBefore(startOn(day, now)) && now.isBefore(end)) return end;
        }
        return null;
    }

    private ZonedDateTime startOn(LocalDate day, ZonedDateTime now) {
        return day.atTime(from).atZone(now.getZone());
    }

    /** @return when the range starts next, after now, or null if it has no days */
    ZonedDateTime nextStart(ZonedDateTime now) {
        for (int i = 0; i <= 7; i++) {
            LocalDate day = now.toLocalDate().plusDays(i);
            if (days.contains(day.getDayOfWeek()) && startOn(day, now).isAfter(now)) return startOn(day, now);
        }
        return null;
    }

    /** Leaves the app open until the range ends, if it covers now. */
    void skip(ZonedDateTime now) {
        ZonedDateTime end = endIfCovered(now);
        if (end != null) mSkippedUntil = end.toInstant();
    }

    JSONObject toJson() throws JSONException {
        JSONArray jsonDays = new JSONArray();
        for (DayOfWeek day : days) jsonDays.put(day.getValue());
        return new JSONObject()
                .put(DAYS, jsonDays)
                .put(FROM, from.toString())
                .put(TO, to.toString())
                .put(SKIPPED_UNTIL, mSkippedUntil.toEpochMilli());
    }

    static LockRange fromJson(JSONObject json) throws JSONException {
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        JSONArray jsonDays = json.getJSONArray(DAYS);
        for (int i = 0; i < jsonDays.length(); i++) days.add(DayOfWeek.of(jsonDays.getInt(i)));
        LockRange range = new LockRange(days, LocalTime.parse(json.getString(FROM)), LocalTime.parse(json.getString(TO)));
        range.mSkippedUntil = Instant.ofEpochMilli(json.getLong(SKIPPED_UNTIL));
        return range;
    }
}
