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

import android.app.Activity;
import android.content.res.Resources;
import android.view.View;

import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The card of a details page with a row of recommended videos, there only when it has some to show. */
public final class RecommendedVideosCard {

    private final Activity mActivity;
    private final CardView mCard;
    private final RecyclerView mRow;
    private final RecommendedVideosAdapter mAdapter;
    // the video the row is for, and the ones it shows
    private long mVideoId = -1;
    private List<Long> mShown = Collections.emptyList();
    // the video whose list is on its way, and what cancels that
    private long mLoadingId = -1;
    private Runnable mCancel = () -> { };

    public RecommendedVideosCard(Activity activity, CardView card) {
        mActivity = activity;
        mCard = card;
        Resources resources = activity.getResources();
        mAdapter = new RecommendedVideosAdapter(activity,
                resources.getDimensionPixelSize(R.dimen.recommended_row_item_width),
                resources.getDimensionPixelSize(R.dimen.recommended_row_image_height));
        mRow = card.findViewById(R.id.recommended_videos);
        mRow.setLayoutManager(new LinearLayoutManager(activity, LinearLayoutManager.HORIZONTAL, false));
        mRow.setAdapter(mAdapter);
    }

    /**
     * Shows the videos recommended for that one, as they are now. A page may ask several times while it
     * loads: the list already on its way is not started again.
     * @param video a video of the library, or null for no recommendation
     */
    public void show(Video video) {
        if (video != null && video.getId() == mLoadingId) return;
        cancel();
        if (video == null) {
            set(-1, Collections.emptyList());
            return;
        }
        if (video.getId() != mVideoId) set(video.getId(), Collections.emptyList());
        mLoadingId = video.getId();
        mCancel = Recommendations.load(mActivity, video, Recommendations.getRowLength(mActivity), videos -> {
            mLoadingId = -1;
            set(video.getId(), videos);
        });
    }

    public void setColor(int color) {
        mCard.setCardBackgroundColor(color);
    }

    /** The list on its way, if any, doesn't come any more. */
    public void cancel() {
        mCancel.run();
        mLoadingId = -1;
    }

    private void set(long videoId, List<Video> videos) {
        List<Long> ids = new ArrayList<>();
        for (Video video : videos) ids.add(video.getId());
        // the same videos again, e.g. back from one of them: the row stays where it was scrolled
        if (videoId == mVideoId && ids.equals(mShown)) return;
        mVideoId = videoId;
        mShown = ids;
        mAdapter.set(videos);
        mRow.scrollToPosition(0);
        mCard.setVisibility(videos.isEmpty() ? View.GONE : View.VISIBLE);
    }
}
