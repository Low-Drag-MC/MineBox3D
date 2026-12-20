# ChangeLogs
## v21.1.0.6
* Added letting more entities through a body than its own (`LevelBodies#ignoreEntity`, `Body#ignoreTag`, `Body#setMoreIgnoredTags`, `Body#setTags`): they move through it, it does not push them and they do not stand on it, on the server and on clients alike, such as a car's body letting through a player climbing in
* Added stand-ins (`SyncedBodies#standIn`, `SyncedBodies#stopStandingIn`, `SyncedBodies#isStandIn`, `SyncedBodies#bodyFor`): one of a client's own bodies takes a synced body's place and runs on that client in step with what it predicts, such as another player's vehicle, starting from where the server last said and run on to now
* Changed a body the rewind holds only from part way through to join the run again at that tick, rather than sitting the whole run out
* Changed what a synced body lets through to reach its copies on clients in place, rather than making them again and losing their interpolation and history
* Changed the body sync protocol, so a server and its clients need to be on the same version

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
