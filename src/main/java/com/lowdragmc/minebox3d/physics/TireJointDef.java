package com.lowdragmc.minebox3d.physics;

/**
 * Box3D's {@code b3TireJointDef}: a wheel that is not a body. Body B is the chassis, body A whatever the wheel stands
 * on. Frame B is the wheel's mount: the suspension runs along its x axis (the wheel hangs below the mount along -x)
 * and the axle along its z. Frame A's position is where the tyre touches the ground, in A's space, and {@link #normal}
 * the ground's normal there. Nothing finds the ground for it: each step the caller casts down from the mount and feeds
 * the hit to {@link TireJoint#setContact}; when the wheel goes onto another body Box3D's own sample destroys the joint
 * and makes a new one on the new ground, the old one's impulses brought over with {@link #carryOver} so the wheel does
 * not drop. Keep {@link #collideConnected} on: the chassis still collides with the ground under it. ⚠️ Box3D marks
 * it experimental.
 */
public final class TireJointDef extends JointDef<TireJoint, TireJointDef> {
    /** The ground's normal at the contact, world space, unit. */
    public float normalX, normalY, normalZ;
    /** m */
    public float radius;
    /** m: half the tyre's width, up to {@link #radius}; how far the contact moves in from the rim as the wheel leans. */
    public float halfWidth;
    /** m: the suspension's travel. */
    public float maxSuspensionLength;
    /** m: where the spring is at rest; past {@link #maxSuspensionLength} preloads it. */
    public float restLength;
    /** The suspension's stiffness, Hz. */
    public float suspensionHertz;
    /** The suspension's damping as it extends; 1 is critical. */
    public float suspensionDampingRatio;
    /** The suspension's damping as it compresses. */
    public float bumpDampingRatio;
    /** N: the most the suspension pushes. */
    public float maxSuspensionForce;
    /** Hz: how stiffly the suspension bottoms out; 0, Box3D's default, is rigid. */
    public float bumpStopHertz;

    public float bumpStopDampingRatio;
    /** Grip across the tyre, as a friction coefficient. */
    public float lateralFriction;
    /** Grip along the tyre, as a friction coefficient: what a brake or a drive can push with. */
    public float rollingFriction;
    /** Rolling resistance, as a fraction of the load. */
    public float rollingResistance;
    /** N */
    public float brakeForce;
    /** m: raises the tyre's friction off the contact along the normal; lower it to keep a car from rolling over. */
    public float tireForceHeight;
    /** N·s: the impulses carried over from the joint this one replaces — see {@link #carryOver}. */
    public float suspensionImpulse, stopImpulse, lateralImpulse, rollingImpulse;

    public TireJointDef() {
        super(JointType.TIRE);
    }

    @Override
    TireJoint wrap(PhysicsWorld world, long id, Body bodyA, Body bodyB) {
        return new TireJoint(world, id, bodyA, bodyB);
    }

    @Override
    void checkFields() {
        Checks.unitVector(normalX, normalY, normalZ, "normal");
        Checks.notNegative(radius, "radius");
        Checks.range(0, halfWidth, "half width");
        Checks.range(halfWidth, radius, "half width and radius");
        Checks.notNegative(maxSuspensionLength, "max suspension length");
        Checks.notNegative(restLength, "rest length");
        Checks.notNegative(suspensionHertz, "suspension hertz");
        Checks.notNegative(suspensionDampingRatio, "suspension damping ratio");
        Checks.notNegative(bumpDampingRatio, "bump damping ratio");
        Checks.notNegative(maxSuspensionForce, "max suspension force");
        Checks.notNegative(bumpStopHertz, "bump stop hertz");
        Checks.notNegative(bumpStopDampingRatio, "bump stop damping ratio");
        Checks.notNegative(lateralFriction, "lateral friction");
        Checks.notNegative(rollingFriction, "rolling friction");
        Checks.notNegative(rollingResistance, "rolling resistance");
        Checks.notNegative(brakeForce, "brake force");
        Checks.finite(tireForceHeight, "tire force height");
        Checks.finite(suspensionImpulse, stopImpulse, 0, "suspension and stop impulses");
        Checks.finite(lateralImpulse, rollingImpulse, 0, "lateral and rolling impulses");
    }

    /** Where the tyre touches the ground: the point in body A's space, the ground's normal in world space. */
    public TireJointDef contact(float x, float y, float z, float normalX, float normalY, float normalZ) {
        positionAX = x;
        positionAY = y;
        positionAZ = z;
        return normal(normalX, normalY, normalZ);
    }

    public TireJointDef normal(float x, float y, float z) {
        normalX = x;
        normalY = y;
        normalZ = z;
        return this;
    }

    public TireJointDef wheel(float radius, float halfWidth) {
        this.radius = radius;
        this.halfWidth = halfWidth;
        return this;
    }

    public TireJointDef suspension(float maxLength, float restLength, float hertz, float dampingRatio) {
        maxSuspensionLength = maxLength;
        this.restLength = restLength;
        suspensionHertz = hertz;
        suspensionDampingRatio = dampingRatio;
        return this;
    }

    public TireJointDef friction(float lateral, float rolling, float rollingResistance) {
        lateralFriction = lateral;
        rollingFriction = rolling;
        this.rollingResistance = rollingResistance;
        return this;
    }

    /** Brings over the impulses of the joint this one replaces on new ground, so the wheel does not drop. */
    public TireJointDef carryOver(TireJoint previous) {
        suspensionImpulse = previous.suspensionImpulse();
        stopImpulse = previous.stopImpulse();
        lateralImpulse = previous.lateralImpulse();
        rollingImpulse = previous.rollingImpulse();
        return this;
    }
}
