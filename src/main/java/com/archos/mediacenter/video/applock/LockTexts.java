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

import android.content.Context;
import android.text.format.DateUtils;

import com.archos.mediacenter.video.R;

import java.text.NumberFormat;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The days, times and numbers of the lock, as the lock screen and the settings write them. */
final class LockTexts {

    private static final int DAYS_IN_WEEK = DayOfWeek.values().length;

    private LockTexts() {}

    /** The days from the first one of the week, three or more in a row as "Sun to Thu". */
    static String days(Context context, Set<DayOfWeek> days, DayOfWeek first) {
        if (days.size() == DAYS_IN_WEEK) return context.getString(R.string.app_lock_every_day);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < DAYS_IN_WEEK; i++) {
            if (!days.contains(first.plus(i))) continue;
            int last = i;
            while (last + 1 < DAYS_IN_WEEK && days.contains(first.plus(last + 1))) last++;
            if (last - i >= 2) {
                parts.add(context.getString(R.string.app_lock_span, day(first.plus(i)), day(first.plus(last))));
                i = last;
            } else {
                parts.add(day(first.plus(i)));
            }
        }
        return String.join(", ", parts);
    }

    private static String day(DayOfWeek day) {
        return day.getDisplayName(TextStyle.SHORT, Locale.getDefault());
    }

    static String times(Context context, LockRange range) {
        return context.getString(R.string.app_lock_span, time(context, range.from), time(context, range.to));
    }

    static String time(Context context, LocalTime time) {
        return format(context, LocalDate.now().atTime(time).atZone(ZoneId.systemDefault()), DateUtils.FORMAT_SHOW_TIME);
    }

    /** When a lock ends: the time, with the day if it is not today. */
    static String end(Context context, ZonedDateTime now, ZonedDateTime end) {
        int flags = DateUtils.FORMAT_SHOW_TIME;
        if (!end.toLocalDate().equals(now.toLocalDate()))
            flags |= DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_SHOW_DATE
                    | DateUtils.FORMAT_NO_YEAR | DateUtils.FORMAT_ABBREV_ALL;
        return format(context, end, flags);
    }

    private static String format(Context context, ZonedDateTime time, int flags) {
        return DateUtils.formatDateTime(context, time.toInstant().toEpochMilli(), flags);
    }

    static String number(int number) {
        return NumberFormat.getIntegerInstance().format(number);
    }
}
