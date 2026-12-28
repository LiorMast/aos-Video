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
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The lock of the app: whether it is locked, by a timed lock or by a range of the schedule, and the
 * taps that open it early. Kept in a preferences file of its own. {@link AppLockGuard} is what keeps
 * the user out. Main thread only.
 */
public final class AppLock {

    private static final Logger log = LoggerFactory.getLogger(AppLock.class);

    static final int MIN_TAPS = 100;
    static final int MAX_TAPS = 100_000;
    private static final int DEFAULT_TAPS = 1_000;
    // taps between two writes: a killed app loses fewer than this
    static final int SAVE_EVERY = 20;

    private static final String PREFERENCES = "app_lock";
    private static final String RANGES = "ranges";
    private static final String TIMED_UNTIL = "timed_until";
    private static final String TAPS_REQUIRED = "taps_required";
    private static final String TAPS = "taps";
    private static final String TAPS_UNTIL = "taps_until";

    private static AppLock sInstance;

    private final SharedPreferences mPreferences;
    private final List<LockRange> mRanges;
    private Instant mTimedUntil;
    private int mTapsRequired;
    private int mTaps;
    // the count is good until the app opens by itself: the next lock starts from zero
    private Instant mTapsUntil;
    private Runnable mOnChange = () -> {};

    static AppLock get(Context context) {
        if (sInstance == null)
            sInstance = new AppLock(context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE));
        return sInstance;
    }

    AppLock(SharedPreferences preferences) {
        mPreferences = preferences;
        mRanges = readRanges(preferences.getString(RANGES, "[]"));
        mTimedUntil = Instant.ofEpochMilli(preferences.getLong(TIMED_UNTIL, 0));
        mTapsRequired = preferences.getInt(TAPS_REQUIRED, DEFAULT_TAPS);
        mTaps = preferences.getInt(TAPS, 0);
        mTapsUntil = Instant.ofEpochMilli(preferences.getLong(TAPS_UNTIL, 0));
    }

    /** Called when the lock changes (not for a tap that doesn't open the app). */
    void setOnChange(Runnable onChange) {
        mOnChange = onChange;
    }

    /** @return when the app opens by itself, or null if it is open */
    ZonedDateTime lockedUntil(ZonedDateTime now) {
        ZonedDateTime until = now.toInstant().isBefore(mTimedUntil) ? mTimedUntil.atZone(now.getZone()) : null;
        for (LockRange range : mRanges) {
            ZonedDateTime end = range.endIfLocked(now);
            if (end != null && (until == null || end.isAfter(until))) until = end;
        }
        return until;
    }

    /** @return when a range of the schedule starts next, or null */
    ZonedDateTime nextLockStart(ZonedDateTime now) {
        ZonedDateTime next = null;
        for (LockRange range : mRanges) {
            ZonedDateTime start = range.nextStart(now);
            if (start != null && (next == null || start.isBefore(next))) next = start;
        }
        return next;
    }

    /** Locks the app from now to then. */
    void lockUntil(ZonedDateTime end) {
        mTimedUntil = end.toInstant();
        changed();
    }

    List<LockRange> getRanges() {
        return Collections.unmodifiableList(mRanges);
    }

    void setRanges(List<LockRange> ranges) {
        List<LockRange> copy = new ArrayList<>(ranges); // may be made from getRanges()
        mRanges.clear();
        mRanges.addAll(copy);
        changed();
    }

    int getTapsRequired() {
        return mTapsRequired;
    }

    void setTapsRequired(int taps) {
        mTapsRequired = Math.max(MIN_TAPS, Math.min(MAX_TAPS, taps));
        save();
    }

    /** @return the taps done on the current lock */
    int getTaps(ZonedDateTime now) {
        return now.toInstant().isBefore(mTapsUntil) ? mTaps : 0;
    }

    /** Counts a tap; the last one opens the app until the next lock. @return whether the app is open */
    boolean tap(ZonedDateTime now) {
        ZonedDateTime until = lockedUntil(now);
        if (until == null) return true;
        mTaps = getTaps(now) + 1;
        mTapsUntil = openAfter(until).toInstant();
        if (mTaps >= mTapsRequired) {
            open(now);
            return true;
        }
        if (mTaps % SAVE_EVERY == 0) save();
        return false;
    }

    /** @return when the app opens after the locks that follow each other without a gap, a week at most */
    private ZonedDateTime openAfter(ZonedDateTime until) {
        ZonedDateTime limit = until.plusWeeks(1);
        ZonedDateTime next;
        while (until.isBefore(limit) && (next = lockedUntil(until)) != null) until = next;
        return until;
    }

    private void open(ZonedDateTime now) {
        mTimedUntil = Instant.EPOCH;
        for (LockRange range : mRanges) range.skip(now);
        mTaps = 0;
        changed();
    }

    private void changed() {
        save();
        mOnChange.run();
    }

    void save() {
        mPreferences.edit()
                .putString(RANGES, writeRanges())
                .putLong(TIMED_UNTIL, mTimedUntil.toEpochMilli())
                .putInt(TAPS_REQUIRED, mTapsRequired)
                .putInt(TAPS, mTaps)
                .putLong(TAPS_UNTIL, mTapsUntil.toEpochMilli())
                .apply();
    }

    private String writeRanges() {
        JSONArray json = new JSONArray();
        try {
            for (LockRange range : mRanges) json.put(range.toJson());
        } catch (JSONException e) {
            log.error("writeRanges", e);
        }
        return json.toString();
    }

    private static List<LockRange> readRanges(String json) {
        List<LockRange> ranges = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) ranges.add(LockRange.fromJson(array.getJSONObject(i)));
        } catch (JSONException e) {
            log.error("readRanges: {}", json, e);
        }
        return ranges;
    }
}
