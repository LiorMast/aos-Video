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
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.archos.mediacenter.video.player.FloatingPlayerService;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Keeps the user out while the app is locked: covers with the lock screen the activity on screen when
 * a lock starts, and any other that comes on screen later. A video that plays in a window of its own
 * (picture-in-picture, floating player) is closed; the full screen player stops once it is covered.
 */
public final class AppLockGuard implements Application.ActivityLifecycleCallbacks {

    private final AppLock mLock;
    private final Supplier<ZonedDateTime> mNow;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mCheck = this::check;
    private final List<Activity> mShown = new ArrayList<>();

    public static void init(Application application) {
        new AppLockGuard(application, AppLock.get(application), ZonedDateTime::now);
    }

    AppLockGuard(Application application, AppLock lock, Supplier<ZonedDateTime> now) {
        mLock = lock;
        mNow = now;
        lock.setOnChange(mCheck);
        application.registerActivityLifecycleCallbacks(this);
        check();
    }

    private void check() {
        ZonedDateTime now = mNow.get();
        // the timer sleeps with the device: that is why an activity that comes on screen is checked too
        mHandler.removeCallbacks(mCheck);
        ZonedDateTime next = mLock.nextLockStart(now);
        if (next != null) mHandler.postDelayed(mCheck, Duration.between(now, next).toMillis() + 1);
        if (mLock.lockedUntil(now) == null) return;

        if (FloatingPlayerService.sFloatingPlayerService != null) FloatingPlayerService.sFloatingPlayerService.onEnd();
        Activity shown = null;
        for (Activity activity : new ArrayList<>(mShown)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInPictureInPictureMode()) activity.finish();
            else shown = activity; // the last one is on top
        }
        if (shown != null && !(shown instanceof AppLockActivity) && !shown.isFinishing()) AppLockActivity.show(shown);
    }

    // the last activity of the list is the last that came on top
    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        mShown.remove(activity);
        mShown.add(activity);
        check();
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        mShown.remove(activity);
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {}

    @Override
    public void onActivityStarted(@NonNull Activity activity) {}

    @Override
    public void onActivityPaused(@NonNull Activity activity) {}

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {}
}
