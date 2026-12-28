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
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.archos.mediacenter.video.R;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.info.VideoInfoActivity;
import com.archos.mediacenter.video.picasso.ThumbnailRequestHandler;
import com.squareup.picasso.Picasso;

import java.util.Collections;
import java.util.List;

/** Videos as a picture with their name under it; a tap opens the details page of the video. */
class RecommendedVideosAdapter extends RecyclerView.Adapter<RecommendedVideosAdapter.Holder> {

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView name;

        Holder(View view) {
            super(view);
            image = view.findViewById(R.id.image);
            name = view.findViewById(R.id.name);
        }
    }

    private final Activity mActivity;
    private final int mItemWidth;
    private final int mImageHeight;
    private List<Video> mVideos = Collections.emptyList();

    /** @param itemWidth in pixels, or MATCH_PARENT for the width of a column */
    RecommendedVideosAdapter(Activity activity, int itemWidth, int imageHeight) {
        mActivity = activity;
        mItemWidth = itemWidth;
        mImageHeight = imageHeight;
        // a list restored after a rotation scrolls back once the videos are there
        setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
    }

    void set(List<Video> videos) {
        mVideos = videos;
        notifyDataSetChanged();
    }

    Video get(int position) {
        return mVideos.get(position);
    }

    void open(Video video) {
        VideoInfoActivity.startInstance(mActivity, video, video.getFileUri(), video.getId());
    }

    @Override
    public int getItemCount() {
        return mVideos.size();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Holder holder = new Holder(LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_recommended_video, parent, false));
        holder.itemView.getLayoutParams().width = mItemWidth;
        holder.image.getLayoutParams().height = mImageHeight;
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Video video = mVideos.get(position);
        holder.name.setText(video.getName());
        // a thumbnail that is not there yet is not made here: that could read every video over the network
        Uri picture = video.hasScraperData() && video.getPosterUri() != null ? video.getPosterUri()
                : ThumbnailRequestHandler.buildUriNoThumbCreation(video.getId());
        Picasso.get().load(picture).fit().centerCrop()
                .placeholder(R.drawable.recommended_video_placeholder)
                .error(R.drawable.recommended_video_placeholder)
                .into(holder.image);
        holder.itemView.setOnClickListener(v -> open(video));
    }
}
