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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The closest videos of each video of the library (VideoLikeness.closest). Finding them compares every
 * video with every other: they are kept in a file. A new or changed video then gets its own; all are found
 * again once 1 in 100 videos changed, since what is rare or usual in the library changes with them.
 */
final class SavedLinks {

    private static final Logger log = LoggerFactory.getLogger(SavedLinks.class);

    // of the file: how many videos got theirs alone since all were found, and how they were compared
    private static final String FOUND_ALONE = "alone " + VideoLikeness.VERSION;
    private static final int ALL_AGAIN_AFTER = 100;

    private SavedLinks() {
    }

    /**
     * @param ids of the videos, in the same order
     * @param count how many closest videos to find for each
     * @param likeness of the videos, asked for only if there is something to find
     * @return the closest videos of each video
     */
    static List<Neighbours> find(List<Long> ids, List<VideoLikeness.Features> videos, int count,
                                 Supplier<VideoLikeness> likeness, RecordFile file, Parallel.Progress progress) {
        Map<String, byte[]> saved = read(file);
        Map<Long, Integer> indexes = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) indexes.put(ids.get(i), i);
        Neighbours[] links = new Neighbours[ids.size()];
        List<Integer> missing = new ArrayList<>();
        int kept = 0;
        for (int i = 0; i < links.length; i++) {
            byte[] record = saved.get(String.valueOf(ids.get(i)));
            if (record != null) kept++;
            if (record != null && ByteBuffer.wrap(record).getInt() == fingerprint(videos.get(i))) links[i] = decode(record, indexes);
            else missing.add(i);
        }
        int alone = saved.isEmpty() ? 0 : ByteBuffer.wrap(saved.get(FOUND_ALONE)).getInt();
        int gone = saved.isEmpty() ? 0 : saved.size() - 1 - kept;
        boolean all = (alone + missing.size() + gone) * (long) ALL_AGAIN_AFTER > links.length;
        if (all && (!missing.isEmpty() || gone > 0 || alone > 0)) {
            missing.clear();
            for (int i = 0; i < links.length; i++) missing.add(i);
        }
        if (missing.isEmpty()) return Arrays.asList(links);

        VideoLikeness compared = likeness.get();
        Parallel.forEach(missing.size(), i -> links[missing.get(i)] = compared.closest(missing.get(i), count), progress);
        Map<String, byte[]> found = new HashMap<>();
        for (int i : missing) found.put(String.valueOf(ids.get(i)), encode(links[i], fingerprint(videos.get(i)), ids));
        found.put(FOUND_ALONE, ByteBuffer.allocate(4).putInt(all ? 0 : alone + missing.size()).array());
        try {
            if (all) file.write(found);
            else file.append(found);
        } catch (IOException e) {
            log.warn("find: not saved", e);
        }
        return Arrays.asList(links);
    }

    private static Map<String, byte[]> read(RecordFile file) {
        try {
            Map<String, byte[]> saved = file.read();
            return saved.containsKey(FOUND_ALONE) ? saved : new HashMap<>();
        } catch (IOException e) {
            log.warn("read: found again", e);
            return new HashMap<>();
        }
    }

    // another one once something that makes the video like others changed
    private static int fingerprint(VideoLikeness.Features video) {
        return Arrays.hashCode(new Object[]{video.path, video.width, video.height, video.size, video.modified,
                Arrays.hashCode(video.picture), Arrays.hashCode(video.screenshots), Arrays.hashCode(video.sound),
                Arrays.hashCode(video.seen)});
    }

    private static byte[] encode(Neighbours neighbours, int fingerprint, List<Long> ids) {
        ByteBuffer record = ByteBuffer.allocate(4 + 12 * neighbours.videos.length).putInt(fingerprint);
        for (int i = 0; i < neighbours.videos.length; i++)
            record.putLong(ids.get(neighbours.videos[i])).putFloat(neighbours.likeness[i]);
        return record.array();
    }

    /** @return the neighbours of the record that are still there */
    private static Neighbours decode(byte[] bytes, Map<Long, Integer> indexes) {
        ByteBuffer record = ByteBuffer.wrap(bytes, 4, bytes.length - 4);
        int[] videos = new int[record.remaining() / 12];
        float[] likeness = new float[videos.length];
        int count = 0;
        while (record.hasRemaining()) {
            Integer video = indexes.get(record.getLong());
            float alike = record.getFloat();
            if (video == null) continue;
            videos[count] = video;
            likeness[count++] = alike;
        }
        return new Neighbours(Arrays.copyOf(videos, count), Arrays.copyOf(likeness, count));
    }
}
