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

import android.graphics.Bitmap;

import com.archos.medialib.IMediaMetadataRetriever;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What a video looks like at its beginning, around its middle and at its end (ScreenshotTimes, PictureEdges). */
final class Screenshots {

    private static final Logger log = LoggerFactory.getLogger(Screenshots.class);

    static final int LENGTH = ScreenshotTimes.COUNT * PictureEdges.LENGTH;

    private Screenshots() {
    }

    /**
     * @param retriever with the video as its data source
     * @return the edges of each screenshot, in the order of ScreenshotTimes, 0 for one that can't be taken;
     * null if none can
     */
    static byte[] take(IMediaMetadataRetriever retriever) {
        long[] times = ScreenshotTimes.of(getDuration(retriever));
        byte[] values = new byte[LENGTH];
        boolean any = false;
        for (int i = 0; i < times.length; i++) {
            Bitmap frame = getFrame(retriever, times[i]);
            if (frame == null) continue;
            System.arraycopy(PictureEdges.of(frame), 0, values, i * PictureEdges.LENGTH, PictureEdges.LENGTH);
            any = true;
        }
        return any ? values : null;
    }

    private static long getDuration(IMediaMetadataRetriever retriever) {
        String duration = retriever.extractMetadata(IMediaMetadataRetriever.METADATA_KEY_DURATION);
        try {
            return duration == null ? 0 : Long.parseLong(duration);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Bitmap getFrame(IMediaMetadataRetriever retriever, long timeMs) {
        try {
            return retriever.getFrameAtTime(timeMs * 1000);
        } catch (RuntimeException e) { // that part of the file is damaged
            if (log.isDebugEnabled()) log.debug("getFrame: none at {} ms", timeMs, e);
            return null;
        }
    }
}
