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
import android.database.Cursor;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.CursorAdapterByVideo;
import com.archos.mediacenter.video.browser.adapters.object.Video;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** The videos as every list shows them, each with a button to approve it and one to deny it. */
final class SuggestedVideosAdapter extends CursorAdapterByVideo {

    private final boolean mInGrid;
    private final BooleanSupplier mCanDecide;
    private final Consumer<Video> mApprove;
    private final Consumer<Video> mDeny;

    /**
     * @param inGrid the buttons are under the video, otherwise at its end
     * @param canDecide whether the buttons are there now
     */
    SuggestedVideosAdapter(Context context, Cursor cursor, boolean inGrid, BooleanSupplier canDecide,
                           Consumer<Video> approve, Consumer<Video> deny) {
        super(context, cursor);
        mInGrid = inGrid;
        mCanDecide = canDecide;
        mApprove = approve;
        mDeny = deny;
    }

    @Override
    public View getView(int position, View convert, ViewGroup parent) {
        LinearLayout row = convert != null ? (LinearLayout) convert : createRow(parent);
        View before = row.getChildCount() > 1 ? row.getChildAt(0) : null;
        View video = super.getView(position, before, row);
        if (video != before) {
            if (before != null) row.removeView(before);
            row.addView(video, 0);
            if (!mInGrid) {
                LinearLayout.LayoutParams size = (LinearLayout.LayoutParams) video.getLayoutParams();
                size.width = 0;
                size.weight = 1;
            }
            video.setActivated(row.isActivated());
        }
        Video shown = getVideoItem(position);
        row.findViewById(R.id.decision).setVisibility(mCanDecide.getAsBoolean() ? View.VISIBLE : View.INVISIBLE);
        row.findViewById(R.id.approve).setOnClickListener(v -> mApprove.accept(shown));
        row.findViewById(R.id.deny).setOnClickListener(v -> mDeny.accept(shown));
        return row;
    }

    private LinearLayout createRow(ViewGroup parent) {
        LinearLayout row = (LinearLayout) LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_suggested_video, parent, false);
        row.setOrientation(mInGrid ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!mInGrid) row.getLayoutParams().width = ViewGroup.LayoutParams.MATCH_PARENT;
        return row;
    }
}
