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
package org.eclipse.imagen.media.cache;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.awt.Point;
import java.awt.image.DataBuffer;
import java.awt.image.Raster;
import java.awt.image.SampleModel;
import java.awt.image.WritableRaster;
import org.eclipse.imagen.TileCache;
import org.eclipse.imagen.TiledImage;
import org.eclipse.imagen.media.util.SunTileCache;
import org.junit.Test;

/** Reproduces collisions without concurrency or external image data. */
public class TileCacheHashCollisionTest {
    private static final SampleModel MODEL =
            new java.awt.image.MultiPixelPackedSampleModel(DataBuffer.TYPE_BYTE, 16, 16, 1);

    private static class CollidingImage extends TiledImage {
        CollidingImage(int y) {
            super(0, y, 16, 16, 0, y, MODEL, null);
        }

        @Override
        public int hashCode() {
            return 42;
        }
    }

    @Test
    public void concurrentCacheKeepsOwnersSeparate() {
        checkOwners(new ConcurrentTileCache());
    }

    @Test
    public void concurrentMultiMapKeepsOwnersSeparate() {
        checkOwners(new ConcurrentTileCacheMultiMap());
    }

    @Test
    public void sunCacheKeepsOwnersSeparate() {
        checkOwners(new SunTileCache());
    }

    private static class EqualBufferedImage extends java.awt.image.BufferedImage {
        EqualBufferedImage() {
            super(16, 16, TYPE_BYTE_BINARY);
        }

        @Override
        public int hashCode() {
            return 42;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof EqualBufferedImage;
        }
    }

    @Test
    public void nonPlanarOwnersAreComparedByIdentity() {
        for (TileCache cache : new TileCache[] {new ConcurrentTileCache(), new ConcurrentTileCacheMultiMap()}) {
            EqualBufferedImage first = new EqualBufferedImage();
            EqualBufferedImage second = new EqualBufferedImage();
            assertEquals(first, second);
            assertNotEquals(CachedTileImpl.hashKey(first), CachedTileImpl.hashKey(second));
            try {
                cache.add(first, 0, 0, first.getRaster());
                cache.add(second, 0, 0, second.getRaster());
                assertSame(first.getRaster(), cache.getTile(first, 0, 0));
                assertSame(second.getRaster(), cache.getTile(second, 0, 0));
                assertEquals(1, cache.getTiles(first).length);
                assertSame(first.getRaster(), cache.getTiles(first)[0]);
                cache.removeTiles(first);
                assertNull(cache.getTile(first, 0, 0));
                assertSame(second.getRaster(), cache.getTile(second, 0, 0));
                cache.remove(second, 0, 0);
                assertNull(cache.getTile(second, 0, 0));
            } finally {
                cache.flush();
            }
        }
    }

    @Test
    public void tileCoordinatesRemainDistinct() {
        CollidingImage owner = new CollidingImage(0);
        // These coordinates collided with the old linearized index for a one-column image.
        assertNotEquals(CachedTileImpl.hashKey(owner, 1, 0), CachedTileImpl.hashKey(owner, 0, 1));
        assertNotEquals(CachedTileImpl.hashKey(owner, -1, 0), CachedTileImpl.hashKey(owner, 0, -1));
        assertEquals(CachedTileImpl.hashKey(owner, -1, 2), CachedTileImpl.hashKey(owner, -1, 2));
    }

    @Test
    public void concurrentImageKeyCreationIsStable() throws Exception {
        EqualBufferedImage owner = new EqualBufferedImage();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.List<java.util.concurrent.Future<Object>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return CachedTileImpl.hashKey(owner);
                }));
            }
            start.countDown();
            Object key = results.get(0).get(10, java.util.concurrent.TimeUnit.SECONDS);
            for (java.util.concurrent.Future<Object> result : results) {
                assertSame(key, result.get(10, java.util.concurrent.TimeUnit.SECONDS));
            }
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    private void checkOwners(TileCache cache) {
        cache.setMemoryCapacity(16 * 1024 * 1024);
        CollidingImage first = new CollidingImage(0);
        CollidingImage second = new CollidingImage(32);
        assertNotSame(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first.getImageID(), second.getImageID());
        WritableRaster firstTile = Raster.createWritableRaster(MODEL, new Point(0, 0));
        WritableRaster secondTile = Raster.createWritableRaster(MODEL, new Point(0, 32));
        secondTile.setSample(0, 32, 0, 1);
        try {
            cache.add(first, 0, 0, firstTile);
            assertSame(firstTile, cache.getTile(first, 0, 0));
            cache.add(second, 0, 0, secondTile);
            assertSame("First owner must retain its own tile", firstTile, cache.getTile(first, 0, 0));
            Raster actual = cache.getTile(second, 0, 0);
            assertEquals(
                    "Second owner must receive a tile at its own coordinates",
                    secondTile.getBounds(),
                    actual.getBounds());
            assertSame("Second owner must receive its own tile", secondTile, actual);
            assertEquals(1, actual.getSample(0, 32, 0));
            cache.removeTiles(first);
            assertNull(cache.getTile(first, 0, 0));
            assertSame(secondTile, cache.getTile(second, 0, 0));
        } finally {
            cache.flush();
        }
    }
}
