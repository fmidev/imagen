/* Copyright 2026 Finnish Meteorological Institute
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */
package org.eclipse.imagen.media.colorindexer;

import static org.junit.Assert.assertEquals;

import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import org.junit.Test;

public class QuantizerTest {
    @Test
    public void extractingTransparentColorPreservesEveryOtherColor() {
        // The transparent histogram entry falls between opaque entries for these colors.
        int[] colors = {0xff6d6d6d, 0xff969696, 0xffbcbcbc, 0x80cdcdcd, 0x00ffffff};
        BufferedImage image = new BufferedImage(colors.length, 1, BufferedImage.TYPE_4BYTE_ABGR);
        image.setRGB(0, 0, colors.length, 1, colors, 0, colors.length);
        ColorIndexer indexer = new Quantizer(256).buildColorIndexer(image);
        IndexColorModel palette = indexer.toIndexColorModel();
        assertEquals(colors.length, palette.getMapSize());
        for (int color : colors) {
            int index = indexer.getClosestIndex(
                    (color >>> 16) & 255, (color >>> 8) & 255, color & 255, (color >>> 24) & 255);
            assertEquals(color, palette.getRGB(index));
        }
    }
}
