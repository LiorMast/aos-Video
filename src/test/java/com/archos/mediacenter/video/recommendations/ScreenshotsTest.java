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
import android.graphics.Color;

import com.archos.medialib.IMediaMetadataRetriever;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.LongFunction;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ScreenshotsTest {

    private final List<Long> mAsked = new ArrayList<>();

    /** @param frames the picture at a time in microseconds */
    private IMediaMetadataRetriever video(String duration, LongFunction<Bitmap> frames) {
        return (IMediaMetadataRetriever) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{IMediaMetadataRetriever.class}, (proxy, method, args) -> {
                    if (method.getName().equals("extractMetadata")) {
                        assertEquals(IMediaMetadataRetriever.METADATA_KEY_DURATION, args[0]);
                        return duration;
                    }
                    assertEquals("getFrameAtTime", method.getName());
                    mAsked.add((Long) args[0]);
                    return frames.apply((Long) args[0]);
                });
    }

    // black, and white from that column on
    private static Bitmap picture(int column) {
        int[] pixels = new int[128 * 72];
        for (int i = 0; i < pixels.length; i++) pixels[i] = i % 128 < column ? Color.BLACK : Color.WHITE;
        return Bitmap.createBitmap(pixels, 128, 72, Bitmap.Config.ARGB_8888);
    }

    private static byte[] part(byte[] values, int screenshot) {
        return Arrays.copyOfRange(values, screenshot * PictureEdges.LENGTH, (screenshot + 1) * PictureEdges.LENGTH);
    }

    @Test
    public void whatEachOneLooksLikeIsInTheOrderOfTheirTimes() {
        byte[] values = Screenshots.take(video("120000", time -> picture((int) (time / 1_000_000))));
        assertEquals(Arrays.asList(3_000_000L, 8_000_000L, 15_000_000L, 30_000_000L, 60_000_000L, 90_000_000L,
                105_000_000L, 112_000_000L, 117_000_000L), mAsked);
        assertEquals(9 * PictureEdges.LENGTH, values.length);
        assertArrayEquals(PictureEdges.of(picture(3)), part(values, 0));
        assertArrayEquals(PictureEdges.of(picture(60)), part(values, 4));
        assertArrayEquals(PictureEdges.of(picture(117)), part(values, 8));
    }

    @Test
    public void oneThatCannotBeTakenIsBlankAndTheOthersCount() {
        byte[] values = Screenshots.take(video("120000", time -> {
            if (time == 3_000_000) return null;
            if (time == 8_000_000) throw new IllegalStateException("getframe returned AVOS_ERR");
            return picture(64);
        }));
        assertArrayEquals(new byte[PictureEdges.LENGTH], part(values, 0));
        assertArrayEquals(new byte[PictureEdges.LENGTH], part(values, 1));
        assertArrayEquals(PictureEdges.of(picture(64)), part(values, 2));
    }

    @Test
    public void aVideoWithoutADurationOrAnyPictureHasNone() {
        assertNull(Screenshots.take(video(null, time -> picture(64))));
        assertNull(Screenshots.take(video("0", time -> picture(64))));
        assertNull(Screenshots.take(video("what", time -> picture(64))));
        assertNull(Screenshots.take(video("120000", time -> null)));
    }
}
