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
import android.os.Bundle;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;

/** The videos recommended for one of them. */
public final class BrowserRecommendedVideos extends BrowserByRankedVideos {

    private static final String ARG_ID = "video_id";
    private static final String ARG_PATH = "video_path";
    private static final String ARG_NAME = "video_name";

    static BrowserRecommendedVideos forVideo(Video video) {
        Bundle args = new Bundle();
        args.putLong(ARG_ID, video.getId());
        args.putString(ARG_PATH, video.getFilePath());
        args.putString(ARG_NAME, video.getName());
        BrowserRecommendedVideos page = new BrowserRecommendedVideos();
        page.setArguments(args);
        return page;
    }

    @Override
    protected Ranker createRanker() {
        long id = requireArguments().getLong(ARG_ID);
        String path = requireArguments().getString(ARG_PATH);
        return (context, filter, limit) -> Recommendations.forVideo(context, id, path, filter, limit);
    }

    @Override
    protected String getActionBarTitle() {
        return getString(R.string.recommended_videos);
    }

    @Override
    protected String getSubtitle() {
        return requireArguments().getString(ARG_NAME);
    }

    @Override
    protected int getOwnOrderLabel() {
        return R.string.recommended_sort;
    }

    @Override
    protected int getNoneMessage() {
        Context context = requireContext();
        return Recommendations.getWeights(context).areZero() ? R.string.recommended_no_weight : R.string.recommended_none;
    }
}
