use super::*;
use std::ffi::c_void;

type JObject = *mut c_void;
type JNIEnv = *const JNINativeInterface;
type Env = *mut JNIEnv;

#[repr(C)]
pub struct JNINativeInterface {
    slots_0_170: [JObject; 171],
    get_array_length: unsafe extern "system" fn(Env, JObject) -> i32,
    slots_172_181: [JObject; 10],
    new_double_array: unsafe extern "system" fn(Env, i32) -> JObject,
    slots_183_203: [JObject; 21],
    get_long_array_region: unsafe extern "system" fn(Env, JObject, i32, i32, *mut i64),
    slot_205: JObject,
    get_double_array_region: unsafe extern "system" fn(Env, JObject, i32, i32, *mut f64),
    slots_207_211: [JObject; 5],
    set_long_array_region: unsafe extern "system" fn(Env, JObject, i32, i32, *const i64),
    slot_213: JObject,
    set_double_array_region: unsafe extern "system" fn(Env, JObject, i32, i32, *const f64),
    slots_215_227: [JObject; 13],
    exception_check: unsafe extern "system" fn(Env) -> u8,
}

fn guarded(call: impl FnOnce() -> Result<i32> + std::panic::UnwindSafe) -> i32 {
    match catch_unwind(call) {
        Ok(Ok(value)) | Ok(Err(value)) => value,
        Err(_) => PANIC,
    }
}

struct Arrays(Env);

impl Arrays {
    unsafe fn new(env: Env) -> Result<Self> {
        if env.is_null() || unsafe { (*env).is_null() } {
            return Err(INVALID_ARGUMENT);
        }
        Ok(Self(env))
    }

    fn table(&self) -> &JNINativeInterface {
        unsafe { &**self.0 }
    }

    fn check(&self) -> Result<()> {
        if unsafe { (self.table().exception_check)(self.0) } != 0 {
            return Err(INVALID_ARGUMENT);
        }
        Ok(())
    }

    fn length(&self, array: JObject) -> Result<usize> {
        if array.is_null() {
            return Err(INVALID_ARGUMENT);
        }
        let len = unsafe { (self.table().get_array_length)(self.0, array) };
        self.check()?;
        usize::try_from(len).map_err(|_| BUFFER_SIZE)
    }

    fn require_length(&self, array: JObject, expected: usize) -> Result<()> {
        if self.length(array)? != expected {
            return Err(BUFFER_SIZE);
        }
        Ok(())
    }

    fn read(&self, array: JObject, values: &mut [f64]) -> Result<()> {
        unsafe {
            (self.table().get_double_array_region)(
                self.0, array, 0, values.len() as i32, values.as_mut_ptr(),
            );
        }
        self.check()
    }

    fn doubles<const N: usize>(&self, array: JObject) -> Result<[f64; N]> {
        self.require_length(array, N)?;
        let mut values = [0.0; N];
        self.read(array, &mut values)?;
        Ok(values)
    }

    fn boxes(&self, array: JObject) -> Result<Vec<f64>> {
        let len = self.length(array)?;
        if len == 0 || !len.is_multiple_of(CUBOID_LEN) {
            return Err(BUFFER_SIZE);
        }
        if len > MAX_BODY_CUBOIDS * CUBOID_LEN {
            return Err(LIMIT_EXCEEDED);
        }
        let mut values = vec![0.0; len];
        self.read(array, &mut values)?;
        Ok(values)
    }

    fn create(&self, out: JObject, operation: impl FnOnce(&mut u64) -> i32,
              rollback: impl FnOnce(u64)) -> Result<i32> {
        self.require_length(out, 1)?;
        let mut handle = 0;
        let status = operation(&mut handle);
        if status == OK {
            unsafe { (self.table().set_long_array_region)(self.0, out, 0, 1, &(handle as i64)) };
            if let Err(error) = self.check() {
                rollback(handle);
                return Err(error);
            }
        }
        Ok(status)
    }
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeAbiVersion(
    _: Env, _: JObject,
) -> i32 {
    guarded(|| Ok(academy_physics_abi_version()))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeEngineVersion(
    _: Env, _: JObject,
) -> i32 {
    guarded(|| Ok(academy_physics_engine_version()))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeCreateWorld(
    env: Env, _: JObject, gravity: JObject, out: JObject,
) -> i32 {
    guarded(|| {
        let arrays = unsafe { Arrays::new(env)? };
        let values = arrays.doubles::<3>(gravity)?;
        arrays.create(out, |id| unsafe {
            academy_physics_world_create(values.as_ptr(), 3, id, 1)
        }, |id| { academy_physics_world_destroy(id); })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeDestroyWorld(
    _: Env, _: JObject, world: i64,
) -> i32 {
    guarded(|| Ok(academy_physics_world_destroy(world as u64)))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeStep(
    _: Env, _: JObject, world: i64, duration: f64, substeps: i32,
) -> i32 {
    guarded(|| Ok(academy_physics_world_step(world as u64, duration, substeps)))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeCreateBody(
    env: Env, _: JObject, world: i64, kind: i32, description: JObject, boxes: JObject, out: JObject,
) -> i32 {
    guarded(|| {
        let arrays = unsafe { Arrays::new(env)? };
        let values = arrays.doubles::<DESCRIPTION_LEN>(description)?;
        let cuboids = arrays.boxes(boxes)?;
        arrays.create(out, |id| unsafe {
            academy_physics_body_create(
                world as u64, kind, values.as_ptr(), DESCRIPTION_LEN as i32,
                cuboids.as_ptr(), cuboids.len() as i32, id, 1,
            )
        }, |id| { academy_physics_body_remove(world as u64, id); })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeState(
    env: Env, _: JObject, world: i64, body: i64, out: JObject,
) -> i32 {
    guarded(|| {
        let arrays = unsafe { Arrays::new(env)? };
        arrays.require_length(out, STATE_LEN)?;
        let mut state = [0.0; STATE_LEN];
        let status = unsafe {
            academy_physics_body_state(world as u64, body as u64, state.as_mut_ptr(), STATE_LEN as i32)
        };
        if status == OK {
            unsafe {
                (arrays.table().set_double_array_region)(env, out, 0, STATE_LEN as i32, state.as_ptr());
            }
            arrays.check()?;
        }
        Ok(status)
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeSetPose(
    env: Env, _: JObject, world: i64, body: i64, pose: JObject,
) -> i32 {
    guarded(|| {
        let values = unsafe { Arrays::new(env)? }.doubles::<7>(pose)?;
        Ok(unsafe { academy_physics_body_set_pose(world as u64, body as u64, values.as_ptr(), 7) })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeSetVelocity(
    env: Env, _: JObject, world: i64, body: i64, velocity: JObject,
) -> i32 {
    guarded(|| {
        let values = unsafe { Arrays::new(env)? }.doubles::<6>(velocity)?;
        Ok(unsafe { academy_physics_body_set_velocity(world as u64, body as u64, values.as_ptr(), 6) })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeImpulse(
    env: Env, _: JObject, world: i64, body: i64, impulse: JObject,
) -> i32 {
    guarded(|| {
        let values = unsafe { Arrays::new(env)? }.doubles::<6>(impulse)?;
        Ok(unsafe { academy_physics_body_impulse_at_point(world as u64, body as u64, values.as_ptr(), 6) })
    })
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeSleep(
    _: Env, _: JObject, world: i64, body: i64,
) -> i32 {
    guarded(|| Ok(academy_physics_body_sleep(world as u64, body as u64)))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeWake(
    _: Env, _: JObject, world: i64, body: i64,
) -> i32 {
    guarded(|| Ok(academy_physics_body_wake(world as u64, body as u64)))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeSetSimulationPaused(
    _: Env, _: JObject, world: i64, body: i64, paused: u8,
) -> i32 {
    guarded(|| Ok(academy_physics_body_set_simulation_paused(world as u64, body as u64, paused.into())))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeRemoveBody(
    _: Env, _: JObject, world: i64, body: i64,
) -> i32 {
    guarded(|| Ok(academy_physics_body_remove(world as u64, body as u64)))
}

#[unsafe(no_mangle)]
pub unsafe extern "system" fn Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeCreateFixedJoint(
    env: Env, _: JObject, world: i64, first: i64, second: i64, anchors: JObject,
) -> i32 {
    guarded(|| {
        let values = unsafe { Arrays::new(env)? }.doubles::<6>(anchors)?;
        Ok(unsafe {
            academy_physics_fixed_joint_create(world as u64, first as u64, second as u64, values.as_ptr(), 6)
        })
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::mem::offset_of;
    use std::ptr::{null, null_mut};

    #[test]
    fn jni_header_offsets() {
        let slot = size_of::<JObject>();
        assert_eq!(offset_of!(JNINativeInterface, get_array_length), 171 * slot);
        assert_eq!(offset_of!(JNINativeInterface, new_double_array), 182 * slot);
        assert_eq!(offset_of!(JNINativeInterface, get_long_array_region), 204 * slot);
        assert_eq!(offset_of!(JNINativeInterface, get_double_array_region), 206 * slot);
        assert_eq!(offset_of!(JNINativeInterface, set_long_array_region), 212 * slot);
        assert_eq!(offset_of!(JNINativeInterface, set_double_array_region), 214 * slot);
        assert_eq!(offset_of!(JNINativeInterface, exception_check), 228 * slot);
    }

    #[test]
    fn catches_unwind_and_preserves_status() {
        assert_eq!(guarded(|| panic!("simulated JNI panic")), PANIC);
        assert_eq!(guarded(|| Err(BUFFER_SIZE)), BUFFER_SIZE);
        assert_eq!(guarded(|| Ok(3601)), 3601);
    }

    #[test]
    fn rejects_missing_environment_before_array_access() {
        let mut table = null();
        for env in [null_mut(), &mut table as Env] {
            let status = unsafe {
                Java_org_academy_internal_common_structure_physics_JniPhysicsAccess_nativeCreateWorld(
                    env, null_mut(), null_mut(), null_mut(),
                )
            };
            assert_eq!(status, INVALID_ARGUMENT);
        }
    }
}
