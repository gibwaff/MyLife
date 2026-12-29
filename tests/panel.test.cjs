const test = require('node:test');
const assert = require('node:assert/strict');
const { configure, restore, catalog } = require('../app/src/main/assets/model.js');

test('invalid storage recovers defaults, intentionally empty panel survives', () => {
    assert.deepEqual(restore('{'), restore(null));
    assert.deepEqual(restore('{"panel":[]}'), { panel: [], active: 'library' });
});
test('restore rejects unknown, duplicate and excess modules', () => {
    const ids = catalog.map(m => m.id);
    const saved = {panel:['unknown','library',ids[0],...ids], active:ids[1]};
    assert.deepEqual(restore(JSON.stringify(saved)), {panel:ids.slice(0,6), active:ids[1]});
});
test('six slots and a fixed library', () => {
    let state = restore(null);
    for (const m of catalog) state = configure(state, 'add', m.id);
    assert.deepEqual(state.panel, catalog.slice(0,6).map(m => m.id));
    assert.deepEqual(configure(state, 'add', 'library'), state);
    assert.deepEqual(configure(state, 'remove', 'library'), state);
});
test('reorder, boundary moves, removal and persistence', () => {
    const initial = restore(null);
    const moved = configure(initial, 'up', 'tasks');
    assert.deepEqual(moved.panel, ['tasks','overview','notes']);
    assert.deepEqual(configure(moved, 'up', 'tasks'), moved);
    assert.deepEqual(configure(moved, 'down', 'tasks'), initial);
    const removed = configure(moved, 'remove', 'overview');
    assert.equal(removed.active, 'library');
    assert.deepEqual(restore(JSON.stringify(removed)), removed);
});

test('drag preserves active tab and rejects locked slots',()=>{
    const {reorder}=require('../app/src/main/assets/model.js');
    const before={panel:['tasks','notes','focus'],active:'notes'};
    assert.deepEqual(reorder(before,'tasks',2),{panel:['notes','focus','tasks'],active:'notes'});
    assert.equal(reorder(before,'library',0),before);
    assert.equal(reorder(before,'tasks',6),before);
});
