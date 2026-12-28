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

import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;

import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Videos that a tap ticks or unticks; a long press opens the details page of the video. */
final class TickedVideosAdapter extends RecommendedVideosAdapter {

    // what changed when it is the ticks only: the pictures stay as they are
    private static final Object TICKS = new Object();

    private final Runnable mOnTicked;
    private Set<String> mTicked = Collections.emptySet();

    /** @param onTicked called when the user ticked or unticked a video */
    TickedVideosAdapter(Activity activity, int itemWidth, int imageHeight, Runnable onTicked) {
        super(activity, itemWidth, imageHeight);
        mOnTicked = onTicked;
    }

    /** @param ticked the paths of the ones that are ticked, kept up to date */
    void set(List<Video> videos, Set<String> ticked) {
        mTicked = ticked;
        set(videos);
    }

    void showTicks() {
        notifyItemRangeChanged(0, getItemCount(), TICKS);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position, @NonNull List<Object> changes) {
        if (changes.isEmpty()) super.onBindViewHolder(holder, position, changes);
        else showTick(holder, get(position).getFilePath());
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        super.onBindViewHolder(holder, position);
        Video video = get(position);
        String path = video.getFilePath();
        showTick(holder, path);
        holder.itemView.setOnClickListener(v -> {
            if (!mTicked.remove(path)) mTicked.add(path);
            showTick(holder, path);
            mOnTicked.run();
        });
        holder.itemView.setOnLongClickListener(v -> {
            open(video);
            return true;
        });
    }

    private void showTick(Holder holder, String path) {
        boolean ticked = mTicked.contains(path);
        holder.itemView.setSelected(ticked); // spoken
        holder.image.setForeground(AppCompatResources.getDrawable(holder.image.getContext(),
                ticked ? R.drawable.video_ticked : R.drawable.video_unticked));
    }
}
