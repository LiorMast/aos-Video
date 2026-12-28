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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/** What the thumbnails look like (PictureEdges), by the name of their file. Each one is read once, then kept in a file. */
final class SavedPictures {

    private static final Logger log = LoggerFactory.getLogger(SavedPictures.class);

    // saved after that many, so that a next time goes on from there
    private static final int SAVED_TOGETHER = 500;
    // of thumbnails that are gone, before the file is written again without them
    private static final int USELESS = 1000;

    private SavedPictures() {
    }

    /**
     * @param reader gives the picture of a thumbnail, or null if it can't be read
     * @return the pictures of the thumbnails that have one. The name of a thumbnail is never used again
     * for another picture (they are named after the time they were made).
     */
    static Map<String, byte[]> read(List<File> thumbnails, RecordFile file, Function<File, byte[]> reader,
                                    Parallel.Progress progress) {
        Map<String, byte[]> saved = new HashMap<>();
        try {
            saved = file.read();
        } catch (IOException e) {
            log.warn("read: read again", e);
        }
        Map<String, byte[]> pictures = new HashMap<>();
        List<File> missing = new ArrayList<>();
        for (File thumbnail : thumbnails) {
            byte[] picture = saved.get(thumbnail.getName());
            if (picture != null) pictures.put(thumbnail.getName(), picture);
            else if (thumbnail.exists()) missing.add(thumbnail);
        }
        try {
            if (saved.size() - pictures.size() > USELESS) file.write(pictures);
            for (int start = 0; start < missing.size(); start += SAVED_TOGETHER) {
                List<File> part = missing.subList(start, Math.min(missing.size(), start + SAVED_TOGETHER));
                int before = start;
                Map<String, byte[]> read = new ConcurrentHashMap<>();
                Parallel.forEach(part.size(), i -> {
                    byte[] picture = reader.apply(part.get(i));
                    read.put(part.get(i).getName(), picture == null ? new byte[0] : picture);
                }, (done, total) -> progress.at(before + done, missing.size()));
                pictures.putAll(read);
                file.append(read);
            }
        } catch (IOException e) {
            log.warn("read: not saved", e);
        }
        pictures.values().removeIf(picture -> picture.length == 0); // not a picture
        return pictures;
    }
}
