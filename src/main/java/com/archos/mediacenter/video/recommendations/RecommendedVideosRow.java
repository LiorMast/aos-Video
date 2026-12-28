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
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

/**
 * A row of videos in a page of a ViewPager. Sideways swipes on it are all for the row: at its end, one
 * more would turn to the next page.
 */
public final class RecommendedVideosRow extends RecyclerView {

    public RecommendedVideosRow(@NonNull Context context, @Nullable AttributeSet attributes) {
        super(context, attributes);
    }

    /** What ViewPager asks before it takes a swipe; the row itself scrolls no further than its ends. */
    @Override
    public boolean canScrollHorizontally(int direction) {
        return getChildCount() > 0;
    }
}
