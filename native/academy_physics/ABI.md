# Academy physics ABI v2

This is a standalone binding foundation, not Minecraft world physics. It owns no
Minecraft objects, block inventories, terrain, players, rendering or persistence.
The implementation is written for this repository against the official
`rapier3d-f64 = 0.36.1` crate.

The pinned toolchain is stable Rust 1.99.0. Enabled Rapier features are only
`dim3`, `f64` and `std`, with default features disabled. In particular, this crate
does not opt into parallel stepping, nightly, optional SIMD configurations or
engine serialization. The upstream crate SHA-256 is
`f4588855e9c5451702147b5c6ddff4d93887f1e59c9504b6ac3571818f6ec3d2`.
`Cargo.lock` is generated from the registry by Cargo and must be committed after
its dependency resolution is verified; it must not be synthesized by hand.

## Calling convention and ownership

The `academy_physics_*` exports use the platform C calling convention (`cdecl` on supported x64
targets). Types are exactly `int32_t`, `uint64_t`, and IEEE-754 `double`. There are
no native-owned output pointers, callbacks, strings, Rust objects or C structs in
the ABI. All functions return a status except `academy_physics_abi_version`, which
returns 2, and `academy_physics_engine_version`, which returns 3601 for Rapier
0.36.1. Array lengths count elements, not bytes, and must match exactly.
ABI 2 adds the required per-body simulation-pause export and its snapshot semantics.
The Java bridge rejects ABI 1 before resolving newer exports; it never silently
loads an older binary. Existing array layouts and manifest format remain unchanged.

The 15 static native methods on `JniPhysicsAccess` use JNI's system calling
convention. The Rust adapter checks array lengths and copies regions to bounded,
aligned storage. Java allocates the one-element `long[]` handles and 26-element
`double[]` snapshots. A handle is a bit-preserving `jlong`, never an address.
The pause flag is a `jboolean`. No array is pinned or retained across calls.
Null and misaligned C pointers are rejected. As with any C ABI, an arbitrary
non-null dangling pointer cannot be made safe by inspecting its numeric value;
the checked Java wrapper must never construct one. Inputs are copied before any
output write, so aliasing input and output buffers does not create Rust aliases.
Output buffers are unchanged on failure.

Calls are serialized by one internal mutex. A world and all bodies are identified
by process-local, nonzero, monotonically allocated `uint64_t` handles. No handle
is a pointer, and deleted handles are never reused in that library instance.
Exhaustion rejects allocation. Passing a body to another world is invalid.
Closing a world invalidates all its bodies. Repeated remove/close returns
`INVALID_HANDLE`; the Java owning wrapper may make its own close idempotent.

Rust unwinding panics are caught at the solver and JNI boundaries. A panic involving
a world permanently marks that world failed, including a partially completed
step or mutation. A failed world cannot be inspected, stepped or mutated; it
can still be destroyed. Non-finite or out-of-domain simulation output similarly
fails the world. No rollback or automatic replay is attempted. Process aborts,
allocation aborts and invalid foreign memory access are not recoverable panics.
After any successful close all owned Rapier state is released. Explicit close is
required; this ABI does not promise a Java cleaner or automatic finalization.

## Status codes

| Value | Name             | Meaning                                                                                        |
|-------|------------------|------------------------------------------------------------------------------------------------|
| 0     | OK               | Complete success; output, if any, is valid.                                                    |
| 1     | INVALID_ARGUMENT | Non-finite/out-of-range value, invalid enum/flag, zero quaternion, null or misaligned pointer. |
| 2     | INVALID_HANDLE   | Unknown world/body, wrong owner, or already closed/removed.                                    |
| 3     | LIMIT_EXCEEDED   | World, body, shape or monotonic-handle capacity exhausted.                                     |
| 4     | BUFFER_SIZE      | Negative, incorrect or non-integral array layout length.                                       |
| 5     | WORLD_FAILED     | This world was already failed, or invalid solver output failed it now.                         |
| 6     | PANIC            | This call caught a Rust unwind; the addressed world is now failed.                             |

Ordinary validation errors do not fail the world or change its contents. Validation
precedes insertion/mutation. Once an engine operation begins, a panic may leave
partial internal changes and therefore permanently fails the world.

## Exports

```c
int32_t academy_physics_abi_version(void);
int32_t academy_physics_engine_version(void);
int32_t academy_physics_world_create(const double *gravity, int32_t gravity_len,
                                    uint64_t *out_world, int32_t out_len);
int32_t academy_physics_world_destroy(uint64_t world);
int32_t academy_physics_world_step(uint64_t world, double total_dt, int32_t substeps);
int32_t academy_physics_body_create(uint64_t world, int32_t kind,
                                   const double *description, int32_t description_len,
                                   const double *cuboids, int32_t cuboids_len,
                                   uint64_t *out_body, int32_t out_len);
int32_t academy_physics_body_state(uint64_t world, uint64_t body,
                                  double *out_state, int32_t out_len);
int32_t academy_physics_body_set_pose(uint64_t world, uint64_t body,
                                     const double *pose, int32_t pose_len);
int32_t academy_physics_body_set_velocity(uint64_t world, uint64_t body,
                                         const double *velocity, int32_t velocity_len);
int32_t academy_physics_body_impulse_at_point(uint64_t world, uint64_t body,
                                             const double *impulse_point, int32_t len);
int32_t academy_physics_body_sleep(uint64_t world, uint64_t body);
int32_t academy_physics_body_wake(uint64_t world, uint64_t body);
int32_t academy_physics_body_set_simulation_paused(uint64_t world, uint64_t body,
                                                  int32_t paused);
int32_t academy_physics_body_remove(uint64_t world, uint64_t body);
int32_t academy_physics_fixed_joint_create(uint64_t world, uint64_t body1, uint64_t body2,
                                           const double *anchors, int32_t anchors_len);
```

`gravity` has 3 doubles. Handle output lengths must be 1. `kind` is 0 for a fixed
body and 1 for a dynamic body. Callers cannot create a kinematic body; simulation
pause internally uses a position-based kinematic while retaining the original kind.

`description` has exactly 21 doubles:

| Offset | Count | Field                                                                                |
|--------|-------|--------------------------------------------------------------------------------------|
| 0      | 3     | Body frame position relative to the Java-owned world origin.                         |
| 3      | 4     | Body orientation quaternion, x/y/z/w.                                                |
| 7      | 3     | Initial linear velocity at the center of mass, in units/second.                      |
| 10     | 3     | Initial angular velocity in world axes, radians/second.                              |
| 13     | 1     | Uniform collider density; positive for dynamic bodies, nonnegative for fixed bodies. |
| 14     | 1     | Friction.                                                                            |
| 15     | 1     | Restitution.                                                                         |
| 16     | 1     | Linear damping.                                                                      |
| 17     | 1     | Angular damping.                                                                     |
| 18     | 1     | Gravity scale.                                                                       |
| 19     | 1     | Explicit per-body CCD enabled: exactly 0 or 1; see the solver defaults below.        |
| 20     | 1     | Automatic sleeping allowed: exactly 0 or 1.                                          |

`cuboids` contains 1 to 256 consecutive 10-double records: local center x/y/z,
local quaternion x/y/z/w, then positive half-extents x/y/z. The entire shape is
one body with several attached cuboid colliders. Overlapping cuboids contribute
their masses independently; the caller must decompose an intended union without
overlap. Collider orientations do not fill holes between boxes.

`out_state` has exactly 26 doubles:

| Offset | Count | Field                                                                                        |
|--------|-------|----------------------------------------------------------------------------------------------|
| 0      | 3     | Body frame position (not center of mass), relative to the world origin.                      |
| 3      | 4     | Body orientation quaternion, x/y/z/w.                                                        |
| 7      | 3     | World-axis linear velocity at center of mass.                                                |
| 10     | 3     | World-axis angular velocity.                                                                 |
| 13     | 1     | Mass. Fixed bodies report 0 as an explicit infinite-mass sentinel.                           |
| 14     | 3     | Center of mass relative to the body frame.                                                   |
| 17     | 3     | Principal moments of inertia about the center of mass. Fixed bodies report zero.             |
| 20     | 4     | Principal-inertia frame quaternion in the body frame, x/y/z/w. Fixed bodies report identity. |
| 24     | 1     | Sleeping: exactly 0 or 1. Fixed bodies report 0.                                             |
| 25     | 1     | Body kind: 0 or 1.                                                                           |

Every successful snapshot is finite. Initial mass properties are available before
the first step. The principal frame can have a different equivalent orientation
for repeated eigenvalues; tests must compare the resulting inertia, not require
a particular eigenvector sign/order.

`pose` has 7 doubles: position followed by x/y/z/w quaternion. Changing a pose is
an explicit teleport and wakes unpaused dynamic bodies; it is not a physical controller.
`velocity` has 6 doubles: linear followed by angular velocity, both in world axes;
changing velocity wakes the dynamic body. Fixed bodies reject velocity, impulse,
sleep and wake operations with `INVALID_ARGUMENT`.
`impulse_point` has 6 doubles: world-axis impulse followed by its application point
relative to the same world origin. The engine applies the impulse about its actual
center of mass and wakes the body for a nonzero impulse. An identical pose or
velocity, or a zero impulse, may leave a sleeping body asleep under Rapier's
no-op handling; call `body_wake` for an explicit wake request.
Explicit sleep sets linear/angular velocity to
zero; wake does not restore a previous velocity. Manual sleep is accepted even if
automatic sleeping was disabled.

`body_set_simulation_paused` accepts `paused` exactly 0 (resume) or 1 (pause),
only for bodies originally created dynamic. Both values reject a fixed body with
`INVALID_ARGUMENT`. Repeating the current flag succeeds without changing saved
motion. Pause retains the same body/collider handles, local mass/COM/inertia,
shape, material, CCD setting and attached fixed joints. It saves linear/angular
velocity and sleeping state, then makes the body a stationary position-based
kinematic. Gravity, contact impulses and connected active bodies cannot move or
wake it into dynamic simulation; other dynamic bodies can still collide with it.
Resume restores the dynamic kind and saved velocities/sleep. Pause is not sleep.

While paused, `out_state` reports the current pose, original kind 1, original
positive mass/inertia, and the saved velocities/sleeping flag. The reported
velocity is a prediction for resumed motion, **not** actual paused solver motion (which is zero). This permits
swept-terrain coverage planning before resuming.
The owning Java wrapper exposes `isSimulationPaused()` separately. Velocity,
impulse, sleep and wake commands reject a paused body with `INVALID_ARGUMENT`,
without failing the world or changing saved motion. Explicit `set_pose` remains
available for recovery and updates both current and kinematic target pose; it
does not change saved velocities/sleep. Removal and world destruction also work
while paused. Pause affects one body: callers must pause/resume every member of
a fixed-jointed assembly before the next simulation step.

`anchors` has 6 doubles: anchor1 x/y/z in body1's local frame, then anchor2
x/y/z in body2's local frame. Both bodies must be live, unpaused dynamic bodies in
the same world; fixed or paused participants reject with `INVALID_ARGUMENT`
before inserting any joint. The joint locks all relative translation and rotation. Body removal also
removes its attached joints.

`total_dt` is the total simulated duration; the engine advances exactly `substeps`
times using `total_dt / substeps`. Wall-clock time and game tick rates are not read.
The caller owns scheduling. Sleeping does not destroy a body or a world.

The binding keeps Rapier 0.36.1's default CCD protections. A CCD flag of 0
disables the explicit per-body CCD request; it does not disable the engine's
automatic CCD for fast dynamic bodies against fixed colliders, nor speculative
contacts. Therefore a body with this flag off can still be stopped by a thin
fixed wall. The flag is not a report that all CCD mechanisms are disabled.

Zero-restitution dynamic bodies additionally enable soft-CCD prediction, bounded by the thinnest
collider's half-extent, so ordinary falling motion gets predictive contacts below
the hard-CCD activation threshold. The unbiased contact stabilization pass uses
eight iterations in worlds containing only inelastic materials to remove residual
separating velocity on touchdown. Worlds with elastic materials keep the default
iteration count to preserve restitution. Normal warm-starting and contact friction
retain their defaults. Voxel face filtering preserves concave patch boundaries
while removing fully covered seams. When an awake compound body contacts fixed
terrain on opposing sides of a local axis, the solver adds up to 0.0001 units
of clearance to contacts along that axis to prevent friction lock. Each contact
is capped at 1% of the thinnest dimension of either collider.

The default normalized maximum linear velocity is 400, and `length_unit` remains
1, so the solver can limit linear speed to 400 units/second after a solver
substep. The binding does not override this limit or the default
`max_ccd_substeps = 1`. That internal CCD setting is distinct from the number of
outer substeps supplied to `academy_physics_world_step`. A successful velocity
setter can report its requested value before stepping and a solver-limited value
after stepping. Contacts, gravity and damping also change velocities normally.

## Limits and validation

- At most 8 live worlds; 256 bodies, 32768 cuboids and 512 fixed joints per world;
  256 cuboids per body. A structure above the per-body limit is split into fixed-jointed
  batches by the Java layer, preserving one rigid assembly.
- `substeps` is 1 through 16; finite `total_dt` is in `(0, 0.1]` seconds, and the
  resulting substep is at least `0.000001` seconds.
- Relative body positions, local shape centers and impulse points: component
  absolute value at most 1,000,000. Half-extents are in `[0.000001, 1024]`.
- Gravity and linear/angular velocity inputs: each component absolute value at
  most 10,000. This is an ABI validation ceiling, not a guarantee that simulation
  will retain that speed; the solver's default linear speed cap is described above.
  Impulse components: absolute value at most 1,000,000,000,000.
- Density is in `[0, 1,000,000,000]`, strictly positive for dynamic bodies.
  Friction is in `[0, 10]`; restitution in `[0, 1]`; damping in `[0, 100]`;
  gravity scale in `[-100, 100]`.
- Fixed bodies require zero initial linear/angular velocities. All scalar values
  must be finite. Quaternions must be nonzero; normalization uses scaling to avoid
  overflow/underflow for finite inputs. Out-of-range inputs are rejected rather
  than silently clamped at the ABI boundary. This does not disable the solver's
  own protections or normal changes caused by simulation.
- Snapshots and every completed substep check all bodies for finite values and
  bounded positions/velocities; invalid output permanently fails the world.

These budgets are prototype work bounds, not advertised gameplay capacity.
Validation of native pointers and bounds does not sandbox arbitrary native callers.

## Platform artifact metadata

`System.load` loads a verified private file once per defining class loader.
Reopening requires the same canonical source path and digest. Closing a wrapper
destroys its worlds; unloading native code belongs to the JVM. A launcher with a
restrictive native access policy must permit JNI for the calling module.

Both `x86_64` and `aarch64` are supported by the packaging contract:

| Platform | Rust target                | Library                    |
|----------|----------------------------|----------------------------|
| windows  | `<arch>-pc-windows-msvc`   | `academy_physics.dll`      |
| linux    | `<arch>-unknown-linux-gnu` | `libacademy_physics.so`    |
| macos    | `<arch>-apple-darwin`      | `libacademy_physics.dylib` |
| android  | `<arch>-linux-android`     | `libacademy_physics.so`    |

Run `:native:testNativePhysicsRust` to test on the host, `:native:buildNativePhysics`
to build a release, and `:native:prepareNativePhysics` to regenerate its envelope
and sidecar under `native/build/generated/native-resources/academy/native_physics/<platform>/`.
Use `-PacademyNativePlatform=android-aarch64` (for example) to cross-build with
the appropriate Rust target; the Gradle build locates the NDK and configures
the Cargo linker automatically. Set `-PacademyCargo` to an absolute Cargo
executable if it is not on PATH, and set `-PacademyCargoOffline=true` to use the
locked offline cache. The `:mod` project depends on the `:native` Java API
subproject and merges its classes and native resources into the final mod JAR.

```properties
format=academy-native-physics-v1
abi=2
engine=rapier3d-f64-0.36.1
platform=windows-x86_64
library=academy_physics.dll
sha256=<actual-library-sha256>
rustVersion=1.99.0
target=x86_64-pc-windows-msvc
sourceSha256=<actual-source-manifest-sha256>
```

`sourceSha256` hashes the sorted relative paths (UTF-8 with forward slashes),
each followed by a NUL byte and the file bytes for `ABI.md`, `Cargo.toml`,
`Cargo.lock`, `rust-toolchain.toml` and `src/**/*.rs`. Java validates provenance
fields when supplied in addition to the required format, ABI, engine, platform,
library filename and actual artifact hash. No library is downloaded at game
runtime and this foundation does not enable Minecraft physics automatically.

## Deployment resolution

Callers do not need JVM properties. The loader resolves the verified artifact in
this order and never probes class paths or downloads:

1. Explicit pair `-Dacademy.nativePhysics.library` and
   `-Dacademy.nativePhysics.manifest` (both required together, absolute paths).
2. Environment pair `ACADEMY_NATIVE_PHYSICS_LIBRARY` and
   `ACADEMY_NATIVE_PHYSICS_MANIFEST`.
3. Home directory from `-Dacademy.nativePhysics.home` or
   `ACADEMY_NATIVE_PHYSICS_HOME`; it must contain the platform library file and
   `academy_physics.properties`.
4. Fixed game-directory layout `academy/native_physics/` beside the installed
   game, holding the same two files with their exact platform names.
5. The in-JAR fallback `academy/native_physics/<platform>/` (a base64
   `.b64` envelope or the raw library plus the manifest).

A partially configured explicit pair, a broken explicit home, or a mismatched
external artifact is an explicit failure; the loader never silently replaces an
explicit selection with the bundled copy. Only Windows x86_64 is bundled initially.
Use trusted deployment directories: a sidecar digest checks integrity, not origin.
