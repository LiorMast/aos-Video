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

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

/**
 * What the screenshots of the videos look like (Screenshots), in a file, or something else that is read of
 * them, in another one (Sounds). Taking them reads every video, most often over the network, for hours in a
 * big library: each video gets them once, and a next time goes on from there.
 */
final class SavedScreenshots {

    /** The videos themselves. */
    interface Source {
        /** @return what the screenshots of the video look like, or null if they can't be taken */
        byte[] take(String path);

        /**
         * @return null if the video is there. The video if only that is missing, or the first folder on the way to it
         * that is, ending with a /: a share that doesn't answer, or a folder with another name by now
         */
        String findMissing(String path);
    }

    // of a video that couldn't be read twice: not tried again
    private static final byte[] NOTHING = {};
    // of a video that couldn't be read, or that the process ended with: something else may have been the reason
    private static final byte[] FAILED_ONCE = {1};

    private static final int STEP = 1000;
    // of a video, about: its key, most of all
    private static final int BYTES_BESIDES = 100;
    // once that many can't be read in a row, it is the server rather than the videos
    private static final int MAX_FAILURES = 5;

    private final File mSaved;
    private final int mLength;
    private final RecordFile mFile;
    // the keys of the videos being read, also in a file: it is still there if the process ended meanwhile
    private final Set<String> mReading = new LinkedHashSet<>();
    private final File mNote;
    // the videos and folders that weren't there this time
    private final Set<String> mMissing = new HashSet<>();
    // how many couldn't be read since the last one that could
    private int mFailures;

    /** @param folder kept when the user clears the cache of the app */
    SavedScreenshots(File folder) {
        this(folder, "screenshots", Screenshots.LENGTH);
    }

    /**
     * @param name of the file
     * @param length how many bytes are kept of a video
     */
    SavedScreenshots(File folder, String name, int length) {
        mSaved = new File(folder, name);
        mLength = length;
        mFile = new RecordFile(mSaved);
        mNote = new File(folder, name + ".reading");
    }

    /** @return what tells a file from another one, or from what it was before */
    static String key(String path, long size) {
        return size + " " + path;
    }

    /** @return what is known by key, in the order it was found: of a video that can't be read, no byte */
    Map<String, byte[]> read() throws IOException {
        Map<String, byte[]> saved = mFile.read();
        saved.values().removeIf(SavedScreenshots::hasFailedOnce);
        return saved;
    }

    /** @return whether so many of the videos have their screenshots that the others can come one at a time */
    static boolean areNearlyAll(int saved, int videos) {
        return saved >= videos * 0.95;
    }

    /** @return a number that changes with about every thousand videos */
    long getSteps() {
        return mSaved.length() / (STEP * (mLength + BYTES_BESIDES));
    }

    /**
     * Until nearly all videos have their screenshots, each new one would change what is like what: they
     * count a part of the library at a time.
     * @param saved from read()
     * @param videos how many there are in the library
     * @return the ones to take into account
     */
    static Map<String, byte[]> settled(Map<String, byte[]> saved, int videos) {
        if (areNearlyAll(saved.size(), videos)) return saved;
        int step = Math.max(1, Math.min(STEP, videos / 10));
        int count = saved.size() / step * step;
        Map<String, byte[]> settled = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> video : saved.entrySet()) {
            if (settled.size() == count) break;
            settled.put(video.getKey(), video.getValue());
        }
        return settled;
    }

    /**
     * Takes the screenshots of the videos that have none yet. The ones that aren't there are for another
     * time, and so is the rest once several in a row can't be read.
     * @param videos their sizes by path, the first ones first
     * @param goOn asked before each video
     * @param atOnce how many videos to read at the same time
     */
    void take(Map<String, Long> videos, Source source, BooleanSupplier goOn, int atOnce) throws IOException {
        Map<String, byte[]> saved = mFile.read();
        for (String key : readNote()) {
            byte[] before = saved.get(key);
            if (before != null && !hasFailedOnce(before)) continue; // it was saved just before the end
            String path = key.substring(key.indexOf(' ') + 1);
            String missingPart = source.findMissing(path);
            if (missingPart != null) { // its server may have been the reason
                mMissing.add(missingPart);
                continue;
            }
            byte[] values = before == null ? FAILED_ONCE : NOTHING;
            mFile.append(Collections.singletonMap(key, values));
            saved.put(key, values);
        }
        writeNote();
        Map<String, String> failed = new LinkedHashMap<>();
        Map<String, String> missing = new LinkedHashMap<>();
        for (Map.Entry<String, Long> video : videos.entrySet()) {
            String key = key(video.getKey(), video.getValue());
            byte[] values = saved.get(key);
            if (values == null) missing.put(video.getKey(), key);
            else if (hasFailedOnce(values)) failed.put(video.getKey(), key);
        }
        takeAll(missing, FAILED_ONCE, source, goOn, atOnce);
        // one of those may end the process again, and would take the ones next to it along
        takeAll(failed, NOTHING, source, goOn, 1);
    }

    /**
     * @param videos their keys by path
     * @param unreadable what to save for one that can't be read
     */
    private void takeAll(Map<String, String> videos, byte[] unreadable, Source source, BooleanSupplier goOn, int atOnce) throws IOException {
        Iterator<Map.Entry<String, String>> left = videos.entrySet().iterator();
        ExecutorService threads = Executors.newFixedThreadPool(atOnce);
        List<Future<?>> all = new ArrayList<>();
        for (int i = 0; i < atOnce; i++) {
            all.add(threads.submit(() -> {
                for (Map.Entry<String, String> video = next(left, goOn); video != null; video = next(left, goOn)) {
                    String missing = source.findMissing(video.getKey());
                    byte[] values = missing == null ? source.take(video.getKey()) : null;
                    if (missing == null && values == null) {
                        missing = source.findMissing(video.getKey()); // since then
                        if (missing == null) values = unreadable;
                    }
                    done(video.getValue(), values, missing);
                }
                return null;
            }));
        }
        threads.shutdown();
        try {
            for (Future<?> thread : all) thread.get();
        } catch (ExecutionException e) {
            if (e.getCause() instanceof Error) throw (Error) e.getCause();
            throw new IOException(e.getCause());
        } catch (InterruptedException e) {
            throw new IOException(e);
        }
    }

    private synchronized Map.Entry<String, String> next(Iterator<Map.Entry<String, String>> left, BooleanSupplier goOn) throws IOException {
        while (left.hasNext() && mFailures < MAX_FAILURES) {
            Map.Entry<String, String> video = left.next();
            if (isMissing(video.getKey())) continue;
            if (!goOn.getAsBoolean()) return null;
            mReading.add(video.getValue());
            writeNote();
            return video;
        }
        return null;
    }

    /**
     * @param values null if nothing is known yet
     * @param missing the video or the folder that isn't there, or null
     */
    private synchronized void done(String key, byte[] values, String missing) throws IOException {
        if (values != null) {
            mFile.append(Collections.singletonMap(key, values));
            mFailures = values == NOTHING || values == FAILED_ONCE ? mFailures + 1 : 0;
        }
        if (missing != null) mMissing.add(missing);
        mReading.remove(key);
        writeNote();
    }

    /** @return whether the last take() found that the video isn't there */
    synchronized boolean isMissing(String path) {
        for (String missing : mMissing) if (path.startsWith(missing)) return true;
        return false;
    }

    private List<String> readNote() throws IOException {
        List<String> keys = new ArrayList<>();
        if (!mNote.exists()) return keys;
        try (DataInputStream in = new DataInputStream(new FileInputStream(mNote))) {
            for (int count = in.readInt(); count > 0; count--) keys.add(in.readUTF());
        } catch (EOFException e) { // the process ended while it was written
            return keys;
        }
        return keys;
    }

    private void writeNote() throws IOException {
        if (mReading.isEmpty()) {
            if (mNote.exists() && !mNote.delete()) throw new IOException("not deleted: " + mNote);
            return;
        }
        File folder = mNote.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("no folder " + folder);
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(mNote))) {
            out.writeInt(mReading.size());
            for (String key : mReading) out.writeUTF(key);
        }
    }

    private static boolean hasFailedOnce(byte[] values) {
        return values.length == FAILED_ONCE.length;
    }
}
