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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PictureEdgesTest {

    @Rule
    public final TemporaryFolder mFolder = new TemporaryFolder();

    // black, and white from that column on
    private static int[] split(int width, int height, int column) {
        int[] pixels = new int[width * height];
        for (int i = 0; i < pixels.length; i++) pixels[i] = i % width < column ? Color.BLACK : Color.WHITE;
        return pixels;
    }

    @Test
    public void aPlainPictureHasNoEdge() {
        int[] pixels = new int[100 * 60];
        Arrays.fill(pixels, Color.rgb(90, 120, 40));
        assertArrayEquals(new byte[PictureEdges.LENGTH], PictureEdges.of(pixels, 100, 60));
    }

    @Test
    public void aPictureThatIsAllButPlainIsBlank() {
        int[] pixels = new int[320 * 180];
        for (int i = 0; i < pixels.length; i++) pixels[i] = Color.rgb(i / 320 / 60, 2, i % 320 / 100); // hardly any light
        assertTrue(PictureEdges.isBlank(PictureEdges.of(pixels, 320, 180), 0));
        assertTrue(PictureEdges.isBlank(new byte[3 * PictureEdges.LENGTH], 2 * PictureEdges.LENGTH));
        // a small logo on black is something
        for (int y = 80; y < 100; y++) for (int x = 140; x < 180; x++) pixels[y * 320 + x] = Color.WHITE;
        byte[] logo = PictureEdges.of(pixels, 320, 180);
        assertFalse(PictureEdges.isBlank(logo, 0));
        byte[] two = new byte[2 * PictureEdges.LENGTH];
        System.arraycopy(logo, 0, two, PictureEdges.LENGTH, logo.length);
        assertTrue(PictureEdges.isBlank(two, 0));
        assertFalse(PictureEdges.isBlank(two, PictureEdges.LENGTH));
    }

    @Test
    public void anEdgeCountsInItsCellsAndDirectionOnly() {
        // from black to white at a third of the width: in the second column of cells, one direction
        byte[] edges = PictureEdges.of(split(330, 210, 120), 330, 210);
        int direction = -1;
        for (int i = 0; i < edges.length; i++) {
            if (edges[i] == 0) continue;
            assertEquals("column of cell " + i, 1, i / 8 % 4);
            if (direction == -1) direction = i % 8;
            assertEquals(direction, i % 8);
        }
        for (int row = 0; row < 3; row++) assertTrue("row " + row, edges[(row * 4 + 1) * 8 + direction] != 0);
        // the other way round, from white to black, is another direction
        int[] turned = split(330, 210, 120);
        for (int i = 0; i < turned.length; i++) turned[i] = turned[i] == Color.BLACK ? Color.WHITE : Color.BLACK;
        assertEquals(0, PictureEdges.of(turned, 330, 210)[(4 + 1) * 8 + direction]);
    }

    @Test
    public void theStrongestEdgesFitInTheBytes() {
        // black and white in turn, one column of the small picture each
        int[] pixels = new int[33 * 21];
        for (int i = 0; i < pixels.length; i++) pixels[i] = (i % 33 + i / 33) % 2 == 0 ? Color.BLACK : Color.WHITE;
        int most = 0;
        for (byte edge : PictureEdges.of(pixels, 33, 21)) most = Math.max(most, edge & 0xff);
        assertTrue("strongest " + most, most > 150);
    }

    @Test
    public void theSizeOfThePictureHardlyMatters() {
        byte[] big = PictureEdges.of(split(1320, 840, 480), 1320, 840);
        byte[] small = PictureEdges.of(split(66, 42, 24), 66, 42);
        byte[] tiny = PictureEdges.of(split(11, 7, 4), 11, 7);
        assertEquals(PictureEdges.LENGTH, tiny.length);
        for (int i = 0; i < big.length; i++) assertEquals(big[i] & 0xff, small[i] & 0xff, 3);
    }

    @Test
    public void aBigPictureGivesAboutTheSameFromAPartOfItsPoints() {
        // slanted stripes, 1920 x 1080
        int[] pixels = new int[1920 * 1080];
        for (int i = 0; i < pixels.length; i++) pixels[i] = (i % 1920 + i / 1920 / 2) / 300 % 2 == 0 ? Color.BLACK : Color.WHITE;
        byte[] all = PictureEdges.of(pixels, 1920, 1080);
        byte[] some = PictureEdges.of(Bitmap.createBitmap(pixels, 1920, 1080, Bitmap.Config.ARGB_8888));
        double product = 0, allSquares = 0, someSquares = 0;
        for (int i = 0; i < all.length; i++) {
            product += (all[i] & 0xff) * (some[i] & 0xff);
            allSquares += (all[i] & 0xff) * (all[i] & 0xff);
            someSquares += (some[i] & 0xff) * (some[i] & 0xff);
        }
        assertEquals("cosine", 1, product / Math.sqrt(allSquares * someSquares), 0.01);
    }

    @Test
    public void readsAThumbnailFile() throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(512, 288, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        Paint white = new Paint();
        white.setColor(Color.WHITE);
        canvas.drawRect(192, 0, 512, 288, white);
        File file = mFolder.newFile("1.jpg");
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
        byte[] expected = PictureEdges.of(split(512, 288, 192), 512, 288);
        byte[] read = PictureEdges.read(file);
        for (int i = 0; i < expected.length; i++) assertEquals("value " + i, expected[i] & 0xff, read[i] & 0xff, 12);
    }

    @Test
    public void aFileThatIsNoPictureOrIsGoneGivesNothing() throws IOException {
        File file = mFolder.newFile("2.jpg");
        Files.write(file.toPath(), new byte[]{1, 2, 3});
        assertNull(PictureEdges.read(file));
        assertNull(PictureEdges.read(new File(mFolder.getRoot(), "none.jpg")));
    }
}
