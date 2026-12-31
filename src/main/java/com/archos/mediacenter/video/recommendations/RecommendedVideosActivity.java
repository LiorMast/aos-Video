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

import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.archos.mediacenter.video.browser.adapters.object.Video;

/** The page with the videos recommended for one of them. */
public class RecommendedVideosActivity extends RankedVideosActivity {

    private static final String EXTRA_VIDEO = "VIDEO";

    /** @param video a video of the library */
    public static void start(Context context, Video video) {
        context.startActivity(new Intent(context, RecommendedVideosActivity.class).putExtra(EXTRA_VIDEO, video));
    }

    @Override
    BrowserByRankedVideos createPage() {
        Video video = getVideo();
        return video == null ? null : BrowserRecommendedVideos.forVideo(video);
    }

    @SuppressWarnings("deprecation") // getSerializableExtra: the typed form is API 33+
    private Video getVideo() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                ? getIntent().getSerializableExtra(EXTRA_VIDEO, Video.class)
                : (Video) getIntent().getSerializableExtra(EXTRA_VIDEO);
    }
}
