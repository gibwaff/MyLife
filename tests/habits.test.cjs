const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {week,dayKey,masks,streak}=require('../examples/habits/web/calendar.js');
test('calendar uses local dates across years, start date and weekly schedule',()=>{
    const dates=week(new Date(2026,0,3,1));
    assert.deepEqual(dates.map(dayKey),['2025-12-28','2025-12-29','2025-12-30','2025-12-31','2026-01-01','2026-01-02','2026-01-03']);
    assert.deepEqual(masks({start:'2025-12-30',days:[1,3,5],marks:['2025-12-31']},dates),[40,8]);
    assert.equal(streak(40,8),0);
    assert.equal(streak(40,40),2);
});
test('Rust WebAssembly and JS agree for all 16,384 weekly inputs',async()=>{
    const {instance}=await WebAssembly.instantiate(fs.readFileSync('examples/habits/web/logic.wasm'));
    for(let s=0;s<128;s++) for(let c=0;c<128;c++) assert.equal(instance.exports.streak(s,c),streak(s,c));
});