#![no_std]
#[panic_handler]
fn panic(_: &core::panic::PanicInfo) -> ! { loop {} }

#[no_mangle]
pub extern "C" fn streak(scheduled: u32, completed: u32) -> u32 {
    let mut count = 0;
    for day in (0..7).rev() {
        let bit = 1 << day;
        if scheduled & bit == 0 { continue; }
        if completed & bit == 0 { break; }
        count += 1;
    }
    count
}