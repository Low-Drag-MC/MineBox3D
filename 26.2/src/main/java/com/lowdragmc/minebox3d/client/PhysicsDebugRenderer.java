package com.lowdragmc.minebox3d.client;

import com.lowdragmc.minebox3d.mc.LevelPhysics;
import com.lowdragmc.minebox3d.mc.entity.EntityProxies;
import com.lowdragmc.minebox3d.physics.Body;
import com.lowdragmc.minebox3d.physics.BodyType;
import com.lowdragmc.minebox3d.physics.Geometry;
import com.lowdragmc.minebox3d.physics.Shape;
import com.lowdragmc.minebox3d.physics.VoxelGrid;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.DebugRenderer;
import net.minecraft.core.SectionPos;
import net.minecraft.gizmos.Gizmo;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.util.ARGB;
import net.minecraft.util.debug.DebugValueAccess;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * <b>Wireframes of the client level's physics</b>, toggled with {@code /minebox3d debug}: one of Minecraft's debug
 * renderers, its lines gizmos.
 *
 * <p>Colours: dynamic awake green, dynamic asleep grey, kinematic and entity proxies cyan, terrain
 * yellow-brown. Terrain is what contacts see — the outlines of the exposed parts of block faces — drawn only
 * within {@link #TERRAIN_RADIUS} blocks, refreshed every {@link #TERRAIN_REFRESH_FRAMES} frames; its lines are
 * pushed a hair off the surface so the block faces do not swallow them.
 */
public final class PhysicsDebugRenderer implements DebugRenderer.SimpleDebugRenderer {

    static final PhysicsDebugRenderer INSTANCE = new PhysicsDebugRenderer();

    private static final int AWAKE = 0xff40e040;
    private static final int ASLEEP = 0xff808080;
    private static final int KINEMATIC = 0xff40d0e0;
    private static final int TERRAIN = 0xffb09040;
    private static final float LINE_WIDTH = 2;
    private static final double TERRAIN_RADIUS = 24;
    private static final int TERRAIN_REFRESH_FRAMES = 10;
    private static final int CIRCLE_SEGMENTS = 16;
    private static final float[] SECTION_BOUNDS = {0, 0, 0, 16, 16, 16};

    private static boolean enabled;

    private final Long2ObjectOpenHashMap<SectionLines> terrainLines = new Long2ObjectOpenHashMap<>();
    private long frame;
    private float[] triangleBuffer = new float[9 * 4096];
    private byte[] flagBuffer = new byte[4096];

    private PhysicsDebugRenderer() {}

    public static boolean toggle() {
        enabled = !enabled;
        return enabled;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /** Lines of one colour, one gizmo for them all: a section of terrain alone has thousands. */
    private static final class Wires implements Gizmo {
        private final int colour;
        /** each line's two ends, one after the other */
        private final List<Vec3> ends = new ArrayList<>();

        Wires(int colour) {
            this.colour = colour;
        }

        void line(Vec3 a, Vec3 b) {
            ends.add(a);
            ends.add(b);
        }

        @Override
        public void emit(GizmoPrimitives primitives, float alphaMultiplier) {
            int argb = ARGB.multiplyAlpha(colour, alphaMultiplier);
            for (int i = 0; i < ends.size(); i += 2) {
                primitives.addLine(ends.get(i), ends.get(i + 1), argb, LINE_WIDTH);
            }
        }
    }

    @Override
    public void emitGizmos(
            double camX, double camY, double camZ, DebugValueAccess debugValues, Frustum frustum, float partialTicks) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!enabled || minecraft.level == null) {
            return;
        }
        LevelPhysics physics = LevelPhysics.existing(minecraft.level);
        if (physics == null) {
            return;
        }
        Vector3d position = new Vector3d();
        Quaternionf rotation = new Quaternionf();
        for (Body body : physics.world().bodies()) {
            if (body.type() == BodyType.STATIC) {
                continue;
            }
            int colour = body.type() == BodyType.KINEMATIC || EntityProxies.entityOf(body) != null
                    ? KINEMATIC
                    : body.isAwake() ? AWAKE : ASLEEP;
            body.renderPosition(partialTicks, position);
            body.renderRotation(partialTicks, rotation);
            Wires wires = new Wires(colour);
            Pose pose = new Pose(position, rotation);
            for (Shape shape : body.shapes()) {
                drawShape(wires, pose, shape.geometry());
            }
            Gizmos.addGizmo(wires);
        }
        frame++;
        VoxelGrid grid = physics.terrain().grid();
        physics.terrain().forEachLoaded(section -> {
            int ox = SectionPos.sectionToBlockCoord(SectionPos.x(section));
            int oy = SectionPos.sectionToBlockCoord(SectionPos.y(section));
            int oz = SectionPos.sectionToBlockCoord(SectionPos.z(section));
            double cx = ox + 8 - camX, cy = oy + 8 - camY, cz = oz + 8 - camZ;
            if (cx * cx + cy * cy + cz * cz > (TERRAIN_RADIUS + 14) * (TERRAIN_RADIUS + 14)
                    || !frustum.isVisible(new AABB(ox, oy, oz, ox + 16, oy + 16, oz + 16))) {
                return;
            }
            SectionLines cached = terrainLines.get(section);
            if (cached == null || frame - cached.frame >= TERRAIN_REFRESH_FRAMES) {
                cached = new SectionLines(frame, sectionLines(grid, section));
                terrainLines.put(section, cached);
            }
            Gizmos.addGizmo(cached.wires);
        });
        // forget sections not drawn for a while
        terrainLines.values().removeIf(cached -> frame - cached.frame > 4 * TERRAIN_REFRESH_FRAMES);
    }

    private record SectionLines(long frame, Wires wires) {}

    /**
     * What contacts see of a section: the edges of its exposed block faces, less the flat ones where the surface
     * carries on in the same plane.
     */
    private Wires sectionLines(VoxelGrid grid, long section) {
        int sx = SectionPos.x(section), sy = SectionPos.y(section), sz = SectionPos.z(section);
        int count = grid.exposedTriangles(sx, sy, sz, SECTION_BOUNDS, triangleBuffer, flagBuffer);
        if (count > flagBuffer.length) {
            triangleBuffer = new float[9 * count];
            flagBuffer = new byte[count];
            count = grid.exposedTriangles(sx, sy, sz, SECTION_BOUNDS, triangleBuffer, flagBuffer);
        }
        Wires wires = new Wires(TERRAIN);
        Vec3 origin = new Vec3(
                SectionPos.sectionToBlockCoord(sx),
                SectionPos.sectionToBlockCoord(sy),
                SectionPos.sectionToBlockCoord(sz));
        int[] bits = {VoxelGrid.FLAT_EDGE_1, VoxelGrid.FLAT_EDGE_2, VoxelGrid.FLAT_EDGE_3};
        Vector3f a = new Vector3f(), b = new Vector3f(), c = new Vector3f(), normal = new Vector3f();
        for (int t = 0; t < count; t++) {
            float[] v = triangleBuffer;
            a.set(v[9 * t], v[9 * t + 1], v[9 * t + 2]);
            b.set(v[9 * t + 3], v[9 * t + 4], v[9 * t + 5]);
            c.set(v[9 * t + 6], v[9 * t + 7], v[9 * t + 8]);
            new Vector3f(b).sub(a).cross(new Vector3f(c).sub(a), normal).normalize(0.004f);
            Vec3 lifted = origin.add(normal.x, normal.y, normal.z);
            Vec3[] corners = {lifted.add(a.x, a.y, a.z), lifted.add(b.x, b.y, b.z), lifted.add(c.x, c.y, c.z)};
            for (int e = 0; e < 3; e++) {
                if ((flagBuffer[t] & bits[e]) != bits[e]) {
                    wires.line(corners[e], corners[(e + 1) % 3]);
                }
            }
        }
        return wires;
    }

    /** Where a body is drawn: its points into the level's. */
    private record Pose(Vector3d position, Quaternionf rotation) {
        Vec3 at(Vector3f local) {
            Vector3f turned = rotation.transform(new Vector3f(local));
            return new Vec3(position.x + turned.x, position.y + turned.y, position.z + turned.z);
        }
    }

    private static void drawShape(Wires wires, Pose pose, Geometry geometry) {
        switch (geometry) {
            case Geometry.Sphere s -> {
                Vector3f centre = new Vector3f(s.cx(), s.cy(), s.cz());
                circle(wires, pose, centre, new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), s.radius());
                circle(wires, pose, centre, new Vector3f(0, 1, 0), new Vector3f(0, 0, 1), s.radius());
                circle(wires, pose, centre, new Vector3f(1, 0, 0), new Vector3f(0, 0, 1), s.radius());
            }
            case Geometry.Capsule c -> {
                Vector3f a = new Vector3f(c.ax(), c.ay(), c.az());
                Vector3f b = new Vector3f(c.bx(), c.by(), c.bz());
                Vector3f axis = new Vector3f(b).sub(a);
                Vector3f u = axis.lengthSquared() > 1e-8f ? new Vector3f(axis).normalize() : new Vector3f(0, 1, 0);
                Vector3f v = Math.abs(u.y) < 0.9f
                        ? new Vector3f(u).cross(0, 1, 0).normalize()
                        : new Vector3f(u).cross(1, 0, 0).normalize();
                Vector3f w = new Vector3f(u).cross(v).normalize();
                circle(wires, pose, a, v, w, c.radius());
                circle(wires, pose, b, v, w, c.radius());
                circle(wires, pose, a, u, v, c.radius());
                circle(wires, pose, b, u, v, c.radius());
                for (Vector3f side : new Vector3f[] {v, w, new Vector3f(v).negate(), new Vector3f(w).negate()}) {
                    Vector3f offset = new Vector3f(side).mul(c.radius());
                    wires.line(pose.at(new Vector3f(a).add(offset)), pose.at(new Vector3f(b).add(offset)));
                }
            }
            case Geometry.Box box -> {
                Quaternionf turn = new Quaternionf(box.qx(), box.qy(), box.qz(), box.qw());
                Vec3[] corners = new Vec3[8];
                for (int i = 0; i < 8; i++) {
                    corners[i] = pose.at(turn.transform(new Vector3f(
                                    (i & 1) == 0 ? -box.hx() : box.hx(),
                                    (i & 2) == 0 ? -box.hy() : box.hy(),
                                    (i & 4) == 0 ? -box.hz() : box.hz()))
                            .add(box.cx(), box.cy(), box.cz()));
                }
                for (int i = 0; i < 8; i++) {
                    for (int bit = 1; bit < 8; bit <<= 1) {
                        if ((i & bit) == 0) {
                            wires.line(corners[i], corners[i | bit]);
                        }
                    }
                }
            }
            case Geometry.Hull hull -> {
                // the vertices only: Java does not keep the hull's edges
                float[] points = hull.points();
                for (int i = 0; i < points.length; i += 3) {
                    Vec3 p = pose.at(new Vector3f(points[i], points[i + 1], points[i + 2]));
                    wires.line(p.add(-0.05, 0, 0), p.add(0.05, 0, 0));
                    wires.line(p.add(0, -0.05, 0), p.add(0, 0.05, 0));
                    wires.line(p.add(0, 0, -0.05), p.add(0, 0, 0.05));
                }
            }
            case Geometry.Mesh mesh -> {
                // meshes on moving bodies are rare
            }
            case Geometry.HeightField field -> {
                // static ground, drawn by whatever made it
            }
        }
    }

    private static void circle(Wires wires, Pose pose, Vector3f centre, Vector3f u, Vector3f v, float radius) {
        Vec3 previous = null;
        for (int i = 0; i <= CIRCLE_SEGMENTS; i++) {
            double angle = 2 * Math.PI * i / CIRCLE_SEGMENTS;
            Vec3 point = pose.at(new Vector3f(u)
                    .mul((float) Math.cos(angle) * radius)
                    .add(new Vector3f(v).mul((float) Math.sin(angle) * radius))
                    .add(centre));
            if (previous != null) {
                wires.line(previous, point);
            }
            previous = point;
        }
    }
}
