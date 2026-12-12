# ChangeLogs
## v21.1.0.5
* Added Box3D's tire joint to the Java API (`TireJointDef`, `TireJoint`): a wheel that is not a body, with suspension, bump stops, grip across and along the tyre and braking, standing where the caller's own cast finds the ground each step (`TireJoint#setContact`). Box3D marks it experimental
* Added a spring torque cap to revolute joints (`RevoluteJointDef#maxSpringTorque`, `RevoluteJoint#setMaxSpringTorque`)
* Added `beforeStep` and `afterStep` to `LevelPhysics.TickListener`, told on either side of each of a tick's physics steps, where forces that act for a whole tick go, such as a vehicle's suspension and tyres
* Updated Box3D to upstream `c49bcc6`
* Fixed mesh contacts missing thin sheets far from the origin, and missing meshes that move under a body
* Fixed a body holding an entity between two of its shapes being flung, the opposite contacts on either side added up in one direction
* Fixed a body a client had predicted as its own having no replica, and so no collision, on that client once it stopped predicting it
* Fixed changing whether entities push a synced body never reaching clients, so entities still pushed it there
* Fixed the Linux native library not linking pthreads, which glibc 2.33 and older keep in a library of its own
