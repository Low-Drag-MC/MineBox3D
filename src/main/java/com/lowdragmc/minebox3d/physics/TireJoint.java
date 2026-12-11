package com.lowdragmc.minebox3d.physics;

import com.lowdragmc.minebox3d.internal.B3;
import org.joml.Vector3f;

/**
 * A {@link JointType#TIRE} joint — see {@link TireJointDef}. The rest of a wheel's tuning is set when it is made; Box3D
 * changes only the contact, the brake and the mount ({@link #setLocalFrameB}, for steering) on a live one.
 */
public final class TireJoint extends Joint {

    TireJoint(PhysicsWorld world, long id, Body bodyA, Body bodyB) {
        super(world, id, bodyA, bodyB);
    }

    @Override
    public JointType type() {
        return JointType.TIRE;
    }

    /**
     * Where the tyre touches the ground this step: the point in body A's space, the ground's normal in world space.
     * The ground must still be body A; on another body, make a new joint.
     */
    public void setContact(float x, float y, float z, float normalX, float normalY, float normalZ) {
        world.enter();
        try {
            checkValid();
            Checks.finite(x, y, z, "contact point");
            Checks.unitVector(normalX, normalY, normalZ, "normal");
            B3.tireJointSetContact(id, x, y, z, normalX, normalY, normalZ);
        } finally {
            world.exit();
        }
    }

    /** {@link #setContact} from a world point, such as a cast's hit, measured on body A where it is now. */
    public void setContactAt(double x, double y, double z, float normalX, float normalY, float normalZ) {
        Vector3f local = bodyA().toLocal(x, y, z, new Vector3f());
        setContact(local.x, local.y, local.z, normalX, normalY, normalZ);
    }

    /** The ground's normal at the contact, world space. */
    public Vector3f normal(Vector3f out) {
        return getVector(JointParam.TIRE_NORMAL, out);
    }

    /** N */
    public float brakeForce() {
        return get(JointParam.TIRE_BRAKE_FORCE);
    }

    public void setBrakeForce(float force) {
        Checks.notNegative(force, "brake force");
        set(JointParam.TIRE_BRAKE_FORCE, force);
    }

    /** m: how far the wheel hangs below its mount now, measured from the contact; not clamped to the travel. */
    public float suspensionLength() {
        return get(JointParam.TIRE_SUSPENSION_LENGTH);
    }

    /** N: how hard the ground pushed the wheel up over the last substep, suspension and bump stop together. */
    public float normalForce() {
        return get(JointParam.TIRE_NORMAL_FORCE);
    }

    /** N: the tyre's grip across it over the last substep. */
    public float lateralForce() {
        return get(JointParam.TIRE_LATERAL_FORCE);
    }

    /** N: the tyre's grip along it over the last substep — brake and rolling resistance. */
    public float rollingForce() {
        return get(JointParam.TIRE_ROLLING_FORCE);
    }

    /** Whether the tyre slid last step: the grip it needed was more than friction allows. */
    public boolean isSaturated() {
        return getFlag(JointParam.TIRE_SATURATED);
    }

    /** N·s, over the last substep — for {@link TireJointDef#carryOver}. */
    public float suspensionImpulse() {
        return get(JointParam.TIRE_SUSPENSION_IMPULSE);
    }

    /** N·s: the bump stop's, as {@link #suspensionImpulse}. */
    public float stopImpulse() {
        return get(JointParam.TIRE_STOP_IMPULSE);
    }

    public float lateralImpulse() {
        return get(JointParam.TIRE_LATERAL_IMPULSE);
    }

    public float rollingImpulse() {
        return get(JointParam.TIRE_ROLLING_IMPULSE);
    }
}
