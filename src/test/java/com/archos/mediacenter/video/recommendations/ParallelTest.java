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

import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class ParallelTest {

    @Test
    public void eachOneIsDoneOnceAndTheProgressEndsAtAll() {
        AtomicIntegerArray done = new AtomicIntegerArray(1000);
        AtomicInteger last = new AtomicInteger();
        Parallel.forEach(1000, done::incrementAndGet, (count, total) -> {
            assertEquals(1000, total);
            last.accumulateAndGet(count, Math::max);
        });
        int[] once = new int[1000];
        Arrays.fill(once, 1);
        for (int i = 0; i < 1000; i++) assertEquals(once[i], done.get(i));
        assertEquals(1000, last.get());
    }

    @Test
    public void nothingToDoIsFine() {
        Parallel.forEach(0, i -> fail(), (count, total) -> { });
    }

    @Test
    public void aFailureIsPassedOn() {
        IllegalStateException failure = new IllegalStateException();
        try {
            Parallel.forEach(100, i -> {
                if (i == 50) throw failure;
            }, (count, total) -> { });
            fail();
        } catch (IllegalStateException e) {
            assertSame(failure, e);
        }
    }
}
