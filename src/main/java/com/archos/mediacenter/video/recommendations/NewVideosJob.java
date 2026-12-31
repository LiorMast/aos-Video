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

package com.archos.mediacenter.video.recommendations;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.content.Context;
import android.os.Build;

import androidx.annotation.RequiresApi;

import com.archos.mediaprovider.video.VideoStore;

import java.util.Map;

/**
 * Reads the newest videos of the library soon after they came in, on battery too unless it is low: it runs
 * when the app opens, then whenever the library changed. All the others wait for the charger, since reading
 * thousands of them takes hours (ScreenshotsJob).
 */
@RequiresApi(Build.VERSION_CODES.O)
public final class NewVideosJob extends ScreenshotsJob {

    private static final int JOB_ID = 2;
    // more than what comes in on a busy day, and read in about 10 minutes
    private static final int MAX_VIDEOS = 200;
    // a scan changes the library again and again: once it was left alone for that long, or after that long at most
    private static final long QUIET_MS = 60_000;
    private static final long MAX_WAIT_MS = 10 * 60_000;

    static JobInfo.Builder in(Context context, long delayMs) {
        return in(context, delayMs, JOB_ID, NewVideosJob.class).setRequiresBatteryNotLow(true);
    }

    @Override
    JobInfo.Builder in(long delayMs) {
        return in(this, delayMs);
    }

    @Override
    Map<String, Long> readVideos() {
        return readVideos(this, MAX_VIDEOS);
    }

    @Override
    void finish(JobParameters params, boolean goOn) {
        if (goOn) super.finish(params, true);
        // instead of telling that this turn ended: what changed since it started then counts for the next one
        else schedule(in(0)
                .setPersisted(false) // can't be with a trigger. The app schedules it again when it opens
                .addTriggerContentUri(new JobInfo.TriggerContentUri(VideoStore.ALL_CONTENT_URI,
                        JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(QUIET_MS)
                .setTriggerContentMaxDelay(MAX_WAIT_MS));
    }
}
