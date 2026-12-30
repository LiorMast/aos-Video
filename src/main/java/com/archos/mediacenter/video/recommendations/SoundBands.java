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

import java.io.IOException;

/**
 * How loud each of 32 pitch bands from 100 to 4500 Hz is, 8 times a second, in parts of a video: its first
 * and last 30 seconds, where the intros and outros are, and 10 seconds each at 25, 50 and 75%. Read by
 * FFmpeg (src/main/jni/soundbands.c): Android's own decoder takes ten times as long.
 */
final class SoundBands {

    static final int COUNT = 32;
    static final int PER_SECOND = 8;

    // of each part, spread evenly over the video
    private static final int[] SECONDS = {30, 10, 10, 10, 30};
    private static final int ALL_SECONDS = 90;

    // what nativeRead gives
    private static final int FINE = 0;
    private static final int NO_SOUND = 1;

    static {
        System.loadLibrary("soundbands");
    }

    private SoundBands() {
    }

    /**
     * @return the bands of each moment, in steps of 0.5 dB from -120 dB on, 0 past the end of the video. No byte if
     * it has no sound, null if it can't be read
     */
    static byte[] read(FileSource file) throws IOException {
        byte[] bands = new byte[ALL_SECONDS * PER_SECOND * COUNT];
        int result = nativeRead(file, file.size, SECONDS, bands);
        if (result == NO_SOUND) return new byte[0];
        return result == FINE ? bands : null;
    }

    private static native int nativeRead(FileSource file, long size, int[] seconds, byte[] bands) throws IOException;
}
