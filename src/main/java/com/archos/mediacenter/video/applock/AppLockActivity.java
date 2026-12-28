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
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Window;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.utils.MiscUtils;
import com.archos.mediacenter.video.utils.ThemeManager;

import java.time.Duration;
import java.time.ZonedDateTime;

/**
 * The lock screen: when the lock ends, and the button to tap to open the app early. {@link AppLockGuard}
 * puts it over the other activities; it closes once the app is open, and Back leaves the app.
 */
public class AppLockActivity extends AppCompatActivity {

    private static final float COUNT_SIZE = 3f; // of the text under it

    private AppLock mLock;
    private TextView mUntil;
    private Button mButton;
    private ProgressBar mProgress;
    private TextView mProgressText;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mRefresh = this::refresh;

    static void show(Activity over) {
        over.startActivity(new Intent(over, AppLockActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager themeManager = ThemeManager.getInstance(this);
        setTheme(themeManager.isBlackTheme() ? R.style.ArchosThemeBlack : R.style.ArchosThemeBlue);
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        themeManager.applyWindowTheme(this);
        setContentView(R.layout.app_lock_activity);
        MiscUtils.applySystemWindowInsets(findViewById(R.id.root), true, (v, left, top, right, bottom) ->
                v.setPadding(left, top, right, bottom));
        mLock = AppLock.get(this);
        mUntil = findViewById(R.id.app_lock_until);
        mButton = findViewById(R.id.app_lock_button);
        mProgress = findViewById(R.id.app_lock_progress);
        mProgressText = findViewById(R.id.app_lock_progress_text);
        mButton.setOnClickListener(v -> {
            mLock.tap(ZonedDateTime.now());
            refresh();
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    protected void onPause() {
        mHandler.removeCallbacks(mRefresh);
        mLock.save();
        super.onPause();
    }

    /** Shows how far the taps are and closes the screen if the app is open, now or when the lock ends. */
    private void refresh() {
        mHandler.removeCallbacks(mRefresh);
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime until = mLock.lockedUntil(now);
        if (until == null) {
            finish();
            return;
        }
        mHandler.postDelayed(mRefresh, Duration.between(now, until).toMillis() + 1);

        int required = mLock.getTapsRequired();
        int taps = mLock.getTaps(now);
        int left = required - taps;
        mUntil.setText(getString(R.string.app_lock_until, LockTexts.end(this, now, until)));
        SpannableStringBuilder label = new SpannableStringBuilder(LockTexts.number(left));
        label.setSpan(new RelativeSizeSpan(COUNT_SIZE), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        mButton.setText(label.append('\n').append(getResources().getQuantityString(R.plurals.app_lock_taps_left, left)));
        mProgress.setMax(required);
        mProgress.setProgress(taps);
        mProgressText.setText(getString(R.string.app_lock_progress, LockTexts.number(taps), LockTexts.number(required)));
    }
}
