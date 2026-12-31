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

import android.app.Application;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/** What the model itself tells of real pictures is measured by CategorySuggestionsAccuracyTest: it doesn't run here. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class PictureModelTest {

    private static final int SIZE = PictureModel.SIZE;

    private static void assertColor(int red, int green, int blue, float[] colors, int x, int y) {
        int from = (y * SIZE + x) * 3;
        assertArrayEquals("at " + x + ", " + y, new float[]{red, green, blue}, Arrays.copyOfRange(colors, from, from + 3), 0.01f);
    }

    @Test
    public void thePictureIsMadeThatSmallAsAWhole() {
        // twice as wide as it is high; the left half is red, the right one is blue
        int[] pixels = new int[4 * SIZE * 2 * SIZE];
        for (int i = 0; i < pixels.length; i++) pixels[i] = i % (4 * SIZE) < 2 * SIZE ? 0xffff0000 : 0xff0000ff;
        float[] colors = PictureModel.shrink(pixels, 4 * SIZE, 2 * SIZE);
        assertEquals(SIZE * SIZE * 3, colors.length);
        assertColor(255, 0, 0, colors, 0, 0);
        assertColor(255, 0, 0, colors, SIZE / 2 - 1, SIZE - 1);
        assertColor(0, 0, 255, colors, SIZE / 2, 0);
        assertColor(0, 0, 255, colors, SIZE - 1, SIZE - 1);
    }

    @Test
    public void eachPointIsTheMeanOfTheOnesItStandsFor() {
        int[] pixels = new int[2 * SIZE * 2 * SIZE];
        for (int i = 0; i < pixels.length; i++) pixels[i] = i % 2 == 0 ? 0xff64320a : 0xffc89632;
        assertColor(150, 100, 30, PictureModel.shrink(pixels, 2 * SIZE, 2 * SIZE), 100, 50);
    }

    @Test
    public void aSmallerPictureIsMadeBigger() {
        float[] colors = PictureModel.shrink(new int[]{0xff0a0a0a, 0xff141414, 0xff1e1e1e, 0xff282828}, 2, 2);
        assertColor(10, 10, 10, colors, 0, 0);
        assertColor(20, 20, 20, colors, SIZE - 1, 0);
        assertColor(30, 30, 30, colors, 0, SIZE - 1);
        assertColor(40, 40, 40, colors, SIZE - 1, SIZE - 1);
    }

    @Test
    public void theValuesAreKeptInAByteEach() {
        assertArrayEquals(new byte[]{(byte) 128, (byte) 192, 64, (byte) 129, 0, (byte) 255},
                PictureModel.toBytes(new float[]{0, 0.25f, -0.25f, 0.004f, -0.9f, 0.9f}));
    }

    @Test
    public void whereItDoesNotWorkItSaysSo() {
        // there is no native library here
        assertThrows(IOException.class, () -> new PictureModel(ApplicationProvider.getApplicationContext()));
    }
}
