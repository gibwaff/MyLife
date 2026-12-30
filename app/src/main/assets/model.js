const catalog = [
    { id: 'overview', name: 'Сегодня', detail: 'Задачи и привычки на день', color: 'rose' },
    { id: 'tasks', name: 'Задачи · демо', detail: 'Установите «Задачи» в каталоге', empty: 'Пока нет задач', color: 'mint' },
    { id: 'notes', name: 'Заметки', detail: 'Мысли и записи', empty: 'Пока нет заметок', color: 'lilac' },
    { id: 'habits', name: 'Привычки · демо', detail: 'Трекер доступен в каталоге', empty: 'Пока нет привычек', color: 'peach' },
    { id: 'calendar', name: 'Календарь', detail: 'События и встречи', empty: 'Пока нет событий', color: 'blue' },
    { id: 'stats', name: 'Статистика', detail: 'Активность по модулям', empty: 'Пока нет данных', color: 'mint' },
    { id: 'focus', name: 'Фокус', detail: 'Сеансы концентрации', empty: 'Пока нет сеансов', color: 'lilac' }
];
const library = { id: 'library', name: 'Библиотека', color: 'rose' };
const limit = 6;
function restore(raw) {
    let saved;
    try { saved = JSON.parse(raw); } catch { saved = null; }
    if (!saved || !Array.isArray(saved.panel)) {
        return { panel: ['overview', 'tasks', 'notes'], active: 'overview' };
    }
    const panel = [...new Set(saved.panel)].filter(id => catalog.some(m => m.id === id)).slice(0, limit);
    return { panel, active: panel.includes(saved.active) ? saved.active : library.id };
}
function configure(state, action, id) {
    const panel = state.panel.slice();
    const index = panel.indexOf(id);
    if (!catalog.some(m => m.id === id)) return state;
    if (action === 'add' && index < 0 && panel.length < limit) panel.push(id);
    if (action === 'remove' && index >= 0) panel.splice(index, 1);
    const offset = action === 'up' ? -1 : action === 'down' ? 1 : 0;
    if (offset && index >= 0 && index + offset >= 0 && index + offset < panel.length) {
        panel.splice(index + offset, 0, panel.splice(index, 1)[0]);
    }
    return { panel, active: panel.includes(state.active) ? state.active : library.id };
}
function reorder(state,id,target) {
    const index=state.panel.indexOf(id);
    if(index<0 || !Number.isInteger(target) || target<0 || target>=state.panel.length || index===target) return state;
    const panel=state.panel.slice();
    panel.splice(index,1);
    panel.splice(target,0,id);
    return {...state,panel};
}
if (typeof module !== 'undefined') module.exports = { restore, configure, reorder, catalog };
