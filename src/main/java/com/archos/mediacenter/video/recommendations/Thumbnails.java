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
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Process;

import com.archos.mediaprovider.video.VideoStore;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

/** The thumbnails of the library videos, and what they show (PictureModel). None is ever made: that reads the video. */
final class Thumbnails implements SavedScreenshots.Source {

    private final Map<String, File> mThumbnails;
    private final PictureModel mModel;

    /** @param thumbnails from byPath() */
    Thumbnails(Map<String, File> thumbnails, PictureModel model) {
        mThumbnails = thumbnails;
        mModel = model;
    }

    /** @return the thumbnail of each video that has one, by the id of the video */
    static Map<Long, File> byId(Context context) {
        Map<Long, File> thumbnails = new HashMap<>();
        try (Cursor c = context.getContentResolver().query(VideoStore.Video.Thumbnails.EXTERNAL_CONTENT_URI, new String[]{
                VideoStore.Video.Thumbnails.VIDEO_ID, VideoStore.Video.Thumbnails.DATA}, null, null, null)) {
            while (c != null && c.moveToNext()) if (c.getString(1) != null) thumbnails.put(c.getLong(0), new File(c.getString(1)));
        }
        return thumbnails;
    }

    /** @return the same by the path of the video */
    static Map<String, File> byPath(Context context) {
        Map<Long, File> byId = byId(context);
        Map<String, File> thumbnails = new HashMap<>();
        try (Cursor c = context.getContentResolver().query(VideoStore.Video.Media.EXTERNAL_CONTENT_URI, new String[]{
                VideoStore.Video.VideoColumns._ID, VideoStore.MediaColumns.DATA}, null, null, null)) {
            while (c != null && c.moveToNext()) {
                File thumbnail = byId.get(c.getLong(0));
                if (thumbnail != null && c.getString(1) != null) thumbnails.put(c.getString(1), thumbnail);
            }
        }
        return thumbnails;
    }

    @Override
    public byte[] take(String path) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        Bitmap thumbnail = BitmapFactory.decodeFile(mThumbnails.get(path).getPath());
        return thumbnail == null ? null : mModel.see(thumbnail);
    }

    /** @return the video, for another time, if its thumbnail was deleted meanwhile */
    @Override
    public String findMissing(String path) {
        File thumbnail = mThumbnails.get(path);
        return thumbnail != null && thumbnail.exists() ? null : path;
    }
}
