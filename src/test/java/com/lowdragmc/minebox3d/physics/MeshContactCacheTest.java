package com.lowdragmc.minebox3d.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

/**
 * <b>Which triangles a body near a mesh is tested against</b>: Box3D keeps, per contact, the mesh triangles around
 * the body and only looks again once the body leaves the box they were gathered in. That box has to be in the mesh's
 * own frame: gathered through float world coordinates it is off by up to half a float step (a whole block 25 million
 * blocks out) and misses a thin sheet, and kept in world coordinates it does not notice the mesh itself moving
 * ({@code 02-box3d-fork.md} §3.1).
 */
class MeshContactCacheTest {

    /** A flat square, {@code half} each way from the origin, facing up (+Y). */
    private static MeshData sheet(float half, int cells) {
        float[] vertices = new float[(cells + 1) * (cells + 1) * 3];
        int k = 0;
        for (int z = 0; z <= cells; z++) {
            for (int x = 0; x <= cells; x++) {
                vertices[k++] = -half + 2 * half * x / cells;
                vertices[k++] = 0;
                vertices[k++] = -half + 2 * half * z / cells;
            }
        }
        int[] indices = new int[cells * cells * 6];
        k = 0;
        for (int z = 0; z < cells; z++) {
            for (int x = 0; x < cells; x++) {
                int a = z * (cells + 1) + x, b = a + 1, c = a + cells + 2, d = a + cells + 1;
                indices[k++] = a;
                indices[k++] = d;
                indices[k++] = c;
                indices[k++] = a;
                indices[k++] = c;
                indices[k++] = b;
            }
        }
        return MeshData.create(vertices, indices, true);
    }

    @Test
    void aBoxLandsOnASmallSheetFarFromTheOrigin() {
        double[] centres = {10_000_000, 25_000_000, -29_000_000};
        int cases = 0;
        StringBuilder fell = new StringBuilder();
        try (MeshData mesh = sheet(0.3f, 1)) {
            for (double centre : centres) {
                for (int i = 0; i < 8; i++) {
                    double x = centre + i * 0.25 + 0.07, z = -centre - i * 0.375 - 0.11, y = 70.37;
                    cases++;
                    try (PhysicsWorld world = PhysicsWorld.create(new WorldDef().gravity(0, -32, 0))) {
                        world.createBody(new BodyDef().position(x, y, z))
                                .createShape(new ShapeDef(), Geometry.Mesh.of(mesh));
                        Body box = world.createBody(
                                new BodyDef().type(BodyType.DYNAMIC).position(x, y + 1, z));
                        box.createShape(new ShapeDef(), Geometry.Box.of(0.15f, 0.15f, 0.15f));
                        for (int step = 0; step < 90; step++) {
                            world.step(1 / 60f, 4);
                        }
                        double rest = box.position(new Vector3d()).y - y;
                        if (!(rest > 0.1)) {
                            fell.append(String.format(Locale.ROOT, "%n  at (%.3f, %.3f): %.3f", x, z, rest));
                        }
                    }
                }
            }
        }
        assertTrue(fell.isEmpty(), "the box rests 0.15 above the sheet in every one of " + cases + " places:" + fell);
    }

    @Test
    void aBoxStaysOnAMeshMovingUnderIt() {
        try (MeshData mesh = sheet(4, 8);
                PhysicsWorld world = PhysicsWorld.create(new WorldDef().gravity(0, -32, 0))) {
            Body floor = world.createBody(new BodyDef().type(BodyType.KINEMATIC).position(0, 0, 0));
            floor.createShape(new ShapeDef().friction(0), Geometry.Mesh.of(mesh));
            Body box = world.createBody(new BodyDef()
                    .type(BodyType.DYNAMIC)
                    .position(0.5, 0.25, 0.5)
                    .enableSleep(false));
            box.createShape(new ShapeDef().friction(0), Geometry.Box.of(0.25f, 0.25f, 0.25f));
            for (int step = 0; step < 30; step++) {
                world.step(1 / 60f, 4);
            }
            // frictionless: the floor slides away under the box, which stays put over other triangles
            Quaternionf still = new Quaternionf();
            for (int step = 1; step <= 60; step++) {
                floor.setTargetTransform(step * 3.0 / 60, 0, 0, still, 1 / 60f);
                world.step(1 / 60f, 4);
            }
            Vector3d p = box.position(new Vector3d());
            assertTrue(p.y > 0.2, "the box is still on the floor, which moved 3 under it: " + p);
        }
    }
}
