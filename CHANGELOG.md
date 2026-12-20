## v21.1.0.6
* Added letting more entities through a body than its own (`LevelBodies#ignoreEntity`, `Body#ignoreTag`, `Body#setMoreIgnoredTags`, `Body#setTags`): they move through it, it does not push them and they do not stand on it, on the server and on clients alike, such as a car's body letting through a player climbing in
* Added stand-ins (`SyncedBodies#standIn`, `SyncedBodies#stopStandingIn`, `SyncedBodies#isStandIn`, `SyncedBodies#bodyFor`): one of a client's own bodies takes a synced body's place and runs on that client in step with what it predicts, such as another player's vehicle, starting from where the server last said and run on to now
* Changed a body the rewind holds only from part way through to join the run again at that tick, rather than sitting the whole run out
* Changed what a synced body lets through to reach its copies on clients in place, rather than making them again and losing their interpolation and history
* Changed the body sync protocol, so a server and its clients need to be on the same version
