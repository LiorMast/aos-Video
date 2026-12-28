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

import android.app.TimePickerDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ToggleButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.widget.TextViewCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.MiscUtils;
import com.archos.mediacenter.video.utils.ThemeManager;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/** The settings of the app lock: the taps that open it, locking now for a while, and the schedule. */
public class AppLockSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager themeManager = ThemeManager.getInstance(this);
        setTheme(themeManager.isBlackTheme() ? R.style.ArchosThemeBlack : R.style.ArchosThemeBlue);
        super.onCreate(savedInstanceState);
        themeManager.applyWindowTheme(this);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        if (savedInstanceState == null)
            getSupportFragmentManager().beginTransaction().replace(android.R.id.content, new SettingsFragment()).commit();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    public static class SettingsFragment extends PreferenceFragmentCompat {

        private static final LocalTime DEFAULT_FROM = LocalTime.of(22, 0);
        private static final LocalTime DEFAULT_TO = LocalTime.of(7, 0);
        private static final int MAX_DAYS = 30;

        private AppLock mLock;
        private DayOfWeek mFirstDay;
        private AlertDialog mDialog;
        private TimePickerDialog mTimePicker;

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            mLock = AppLock.get(requireContext());
            mFirstDay = WeekFields.of(Locale.getDefault()).getFirstDayOfWeek();
            setPreferenceScreen(getPreferenceManager().createPreferenceScreen(requireContext()));
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            MiscUtils.applySystemWindowInsets(view);
        }

        @Override
        public void onResume() {
            super.onResume();
            refresh();
        }

        @Override
        public void onStop() {
            if (mTimePicker != null) mTimePicker.dismiss();
            if (mDialog != null) mDialog.dismiss();
            super.onStop();
        }

        private void refresh() {
            PreferenceGroup screen = getPreferenceScreen();
            screen.removeAll();
            add(screen, getString(R.string.app_lock_taps_required), LockTexts.number(mLock.getTapsRequired()), this::askTaps);
            add(screen, getString(R.string.app_lock_now), getString(R.string.app_lock_now_summary), this::askDuration);
            PreferenceCategory schedule = new PreferenceCategory(requireContext());
            schedule.setTitle(R.string.app_lock_schedule);
            schedule.setIconSpaceReserved(false);
            screen.addPreference(schedule);
            for (LockRange range : mLock.getRanges())
                add(schedule, LockTexts.days(requireContext(), range.days, mFirstDay),
                        LockTexts.times(requireContext(), range), () -> editRange(range));
            add(schedule, getString(R.string.app_lock_add_range), null, () -> editRange(null));
        }

        private void add(PreferenceGroup group, String title, @Nullable String summary, Runnable onClick) {
            Preference preference = new Preference(requireContext());
            preference.setTitle(title);
            preference.setSummary(summary);
            preference.setIconSpaceReserved(false);
            preference.setPersistent(false);
            preference.setOnPreferenceClickListener(p -> {
                onClick.run();
                return true;
            });
            group.addPreference(preference);
        }

        private AlertDialog.Builder dialog(int title) {
            return new AlertDialog.Builder(requireContext())
                    .setTitle(title)
                    .setNegativeButton(android.R.string.cancel, null);
        }

        private Button okButton() {
            return mDialog.getButton(DialogInterface.BUTTON_POSITIVE);
        }

        // ---- taps ----

        private void askTaps() {
            View view = getLayoutInflater().inflate(R.layout.app_lock_taps_dialog, null);
            EditText field = view.findViewById(R.id.app_lock_taps_field);
            field.setText(String.valueOf(mLock.getTapsRequired()));
            field.selectAll();
            mDialog = dialog(R.string.app_lock_taps_required)
                    .setMessage(getString(R.string.app_lock_taps_bounds,
                            LockTexts.number(AppLock.MIN_TAPS), LockTexts.number(AppLock.MAX_TAPS)))
                    .setView(view)
                    .setPositiveButton(android.R.string.ok, (d, which) -> {
                        mLock.setTapsRequired(taps(field));
                        refresh();
                    })
                    .show();
            field.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {}

                @Override
                public void afterTextChanged(Editable s) {
                    int taps = taps(field);
                    okButton().setEnabled(taps >= AppLock.MIN_TAPS && taps <= AppLock.MAX_TAPS);
                }
            });
        }

        // the field takes 6 digits at most
        private static int taps(EditText field) {
            String text = field.getText().toString();
            return text.isEmpty() ? 0 : Integer.parseInt(text);
        }

        // ---- lock now ----

        private void askDuration() {
            View view = getLayoutInflater().inflate(R.layout.app_lock_duration_dialog, null);
            NumberPicker days = picker(view, R.id.app_lock_days_picker, MAX_DAYS, 0);
            NumberPicker hours = picker(view, R.id.app_lock_hours, 23, 1);
            NumberPicker minutes = picker(view, R.id.app_lock_minutes, 59, 0);
            mDialog = dialog(R.string.app_lock_now)
                    .setView(view)
                    .setPositiveButton(android.R.string.ok, (d, which) -> {
                        // a number typed in a picker counts once it loses the focus
                        view.clearFocus();
                        Duration duration = Duration.ofDays(days.getValue())
                                .plusHours(hours.getValue()).plusMinutes(minutes.getValue());
                        if (!duration.isZero())
                            confirmLock(ZonedDateTime.now().plus(duration),
                                    () -> mLock.lockUntil(ZonedDateTime.now().plus(duration)));
                    })
                    .show();
        }

        private static NumberPicker picker(View view, int id, int max, int value) {
            NumberPicker picker = view.findViewById(id);
            picker.setMaxValue(max);
            picker.setValue(value);
            return picker;
        }

        /** Asks before something that locks the app at once: the settings are behind the lock too. */
        private void confirmLock(ZonedDateTime end, Runnable lock) {
            mDialog = dialog(R.string.app_lock_confirm_title)
                    .setMessage(getString(R.string.app_lock_confirm_message,
                            LockTexts.end(requireContext(), ZonedDateTime.now(), end), LockTexts.number(mLock.getTapsRequired())))
                    .setPositiveButton(R.string.app_lock_confirm_yes, (d, which) -> lock.run())
                    .show();
        }

        // ---- schedule ----

        /** @param edited the range to change, or null to add one */
        private void editRange(@Nullable LockRange edited) {
            Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
            if (edited != null) days.addAll(edited.days);
            LocalTime[] times = edited != null
                    ? new LocalTime[] { edited.from, edited.to } : new LocalTime[] { DEFAULT_FROM, DEFAULT_TO };

            View view = getLayoutInflater().inflate(R.layout.app_lock_range_dialog, null);
            addDayButtons(view.findViewById(R.id.app_lock_days), days);
            bindTime(view.findViewById(R.id.app_lock_from), R.string.app_lock_from, times[0], time -> times[0] = time);
            bindTime(view.findViewById(R.id.app_lock_to), R.string.app_lock_to, times[1], time -> times[1] = time);
            AlertDialog.Builder builder = dialog(R.string.app_lock_range)
                    .setView(view)
                    .setPositiveButton(android.R.string.ok,
                            (d, which) -> saveRange(edited, new LockRange(days, times[0], times[1])));
            if (edited != null)
                builder.setNeutralButton(R.string.delete, (d, which) -> replaceRange(edited, null));
            mDialog = builder.show();
            okButton().setEnabled(!days.isEmpty());
        }

        private void addDayButtons(ViewGroup parent, Set<DayOfWeek> days) {
            for (int i = 0; i < DayOfWeek.values().length; i++) {
                DayOfWeek day = mFirstDay.plus(i);
                String name = day.getDisplayName(TextStyle.SHORT, Locale.getDefault());
                ToggleButton button = new ToggleButton(requireContext());
                button.setTextOn(name);
                button.setTextOff(name);
                button.setAllCaps(false);
                button.setMinWidth(0);
                button.setMinimumWidth(0);
                button.setPadding(0, button.getPaddingTop(), 0, button.getPaddingBottom());
                button.setMaxLines(1);
                TextViewCompat.setAutoSizeTextTypeWithDefaults(button, TextViewCompat.AUTO_SIZE_TEXT_TYPE_UNIFORM);
                button.setBackgroundTintList(AppCompatResources.getColorStateList(requireContext(), R.color.app_lock_day));
                button.setChecked(days.contains(day));
                button.setOnCheckedChangeListener((b, checked) -> {
                    if (checked) days.add(day);
                    else days.remove(day);
                    okButton().setEnabled(!days.isEmpty());
                });
                parent.addView(button, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            }
        }

        private void bindTime(Button button, int label, LocalTime initial, Consumer<LocalTime> onPicked) {
            LocalTime[] time = { initial };
            button.setText(getString(label, LockTexts.time(requireContext(), initial)));
            button.setOnClickListener(v -> {
                mTimePicker = new TimePickerDialog(requireContext(), (picker, hour, minute) -> {
                    time[0] = LocalTime.of(hour, minute);
                    button.setText(getString(label, LockTexts.time(requireContext(), time[0])));
                    onPicked.accept(time[0]);
                }, time[0].getHour(), time[0].getMinute(), DateFormat.is24HourFormat(requireContext()));
                mTimePicker.show();
            });
        }

        private void saveRange(@Nullable LockRange edited, LockRange range) {
            ZonedDateTime end = range.endIfLocked(ZonedDateTime.now());
            if (end == null) replaceRange(edited, range);
            else confirmLock(end, () -> replaceRange(edited, range));
        }

        /** Puts the range in the place of the old one; null for old adds it, null for range deletes the old one. */
        private void replaceRange(@Nullable LockRange old, @Nullable LockRange range) {
            List<LockRange> ranges = new ArrayList<>(mLock.getRanges());
            int index = old != null ? ranges.indexOf(old) : ranges.size();
            if (old != null) ranges.remove(index);
            if (range != null) ranges.add(index, range);
            mLock.setRanges(ranges);
            refresh();
        }
    }
}
