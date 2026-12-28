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
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.google.android.material.chip.ChipGroup;

import java.util.Collections;
import java.util.List;

/** Groups of videos to review: how many are ticked, the videos in a row, and pills of what can be done with them. */
final class ReviewGroupsAdapter extends RecyclerView.Adapter<ReviewGroupsAdapter.Holder> {

    interface Page {
        CharSequence getTitle(ReviewGroup group);

        /** Adds the pills of what can be done with the ticked videos. */
        void addPills(ChipGroup pills, ReviewGroup group);
    }

    private static final float DISABLED_ALPHA = 0.4f;

    private final Activity mActivity;
    private final Page mPage;
    // the pictures of a group that scrolled away serve the next one
    private final RecyclerView.RecycledViewPool mPictures = new RecyclerView.RecycledViewPool();
    private List<ReviewGroup> mGroups = Collections.emptyList();

    ReviewGroupsAdapter(Activity activity, Page page) {
        mActivity = activity;
        mPage = page;
    }

    void set(List<ReviewGroup> groups) {
        mGroups = groups;
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return mGroups.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_suggestion_group, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        holder.bind(mGroups.get(position));
    }

    final class Holder extends RecyclerView.ViewHolder {
        private final CheckBox mTitle;
        private final RecyclerView mRow;
        private final ChipGroup mPills;
        private final TickedVideosAdapter mVideos;
        private ReviewGroup mGroup;

        Holder(View view) {
            super(view);
            mTitle = view.findViewById(R.id.title);
            mRow = view.findViewById(R.id.videos);
            mPills = view.findViewById(R.id.pills);
            Resources resources = view.getResources();
            mVideos = new TickedVideosAdapter(mActivity, resources.getDimensionPixelSize(R.dimen.suggestion_item_width),
                    resources.getDimensionPixelSize(R.dimen.suggestion_image_height), this::showTicks);
            mRow.setLayoutManager(new LinearLayoutManager(mActivity, LinearLayoutManager.HORIZONTAL, false));
            mRow.setRecycledViewPool(mPictures);
            mRow.setAdapter(mVideos);
            mTitle.setOnClickListener(v -> tickAll());
        }

        void bind(ReviewGroup group) {
            mGroup = group;
            mVideos.set(group.videos, group.ticked);
            mRow.scrollToPosition(0);
            mPills.removeAllViews();
            mPage.addPills(mPills, group);
            showTicks();
        }

        // or none, if all of them are
        private void tickAll() {
            if (mGroup.ticked.size() == mGroup.videos.size()) mGroup.ticked.clear();
            else for (Video video : mGroup.videos) mGroup.ticked.add(video.getFilePath());
            mVideos.showTicks();
            showTicks();
        }

        private void showTicks() {
            mTitle.setText(mPage.getTitle(mGroup));
            mTitle.setChecked(mGroup.ticked.size() == mGroup.videos.size());
            boolean any = !mGroup.ticked.isEmpty();
            for (int i = 0; i < mPills.getChildCount(); i++) {
                mPills.getChildAt(i).setEnabled(any);
                mPills.getChildAt(i).setAlpha(any ? 1 : DISABLED_ALPHA);
            }
        }
    }
}
