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

/** How much each part of the score of a recommended video counts, from 0 (left out) up. */
public final class Weights {

    public final int categories;
    public final int names;
    public final int habits;

    public Weights(int categories, int names, int habits) {
        this.categories = categories;
        this.names = names;
        this.habits = habits;
    }

    int sum() {
        return categories + names + habits;
    }

    /** @return true when every part is left out: nothing can be ranked */
    public boolean areZero() {
        return sum() == 0;
    }
}
