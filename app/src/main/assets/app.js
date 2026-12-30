const paths = {
    overview: '<rect x="3" y="3" width="7" height="7" rx="2"/><rect x="14" y="3" width="7" height="7" rx="2"/><rect x="3" y="14" width="7" height="7" rx="2"/><rect x="14" y="14" width="7" height="7" rx="2"/>',
    tasks: '<rect x="4" y="4" width="16" height="16" rx="4"/><path d="m8 12 3 3 5-6"/>',
    notes: '<path d="M5 4h14v12l-5 5H5z M14 21v-6h5 M8 8h8 M8 11h6"/>',
    habits: '<path d="M5 19C3 8 10 5 20 4c0 10-4 16-13 14m-3 3 10-11"/>',
    calendar: '<rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v5m10-5v5M3 11h18"/>',
    stats: '<path d="M4 20V12m7 8V4m7 16V9"/>',
    focus: '<circle cx="12" cy="12" r="9"/><circle cx="12" cy="12" r="4"/>',
    library: '<path d="M4 4h4v16H4zm7 0h3v16h-3zm5 2 3-1 4 14-3 1z"/>',
    settings: '<path d="M3 8h7m4 0h7M3 16h11m4 0h3"/><circle cx="12" cy="8" r="2"/><circle cx="16" cy="16" r="2"/>',
    arrow: '<path d="m9 6 6 6-6 6"/>', add: '<path d="M12 5v14M5 12h14"/>',
    remove: '<path d="M5 12h14"/>', up: '<path d="m6 15 6-6 6 6"/>', down: '<path d="m6 9 6 6 6-6"/>'
};
function icon(id) {
    if (typeof modules !== "undefined" && modules[id]?.image) return `<img class="module-icon" alt="" src="data:image/png;base64,${modules[id].image}">`;
    return `<svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">${paths[id]}</svg>`;
}
const escapeText = text => String(text).replace(/[&<>"']/g, ch => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'})[ch]);
for (const item of JSON.parse(window.MyLife?.installedModules?.() || '[]')) {
    if (!/^[a-z][a-z0-9.-]+$/.test(item.id)) continue;
    paths[item.id] = item.id === 'example.habits' ? paths.habits : paths.overview;
    catalog.push({id:item.id, name:escapeText(item.name), detail:escapeText(item.author), color:'rose', image:/^[A-Za-z0-9+/=]+$/.test(item.image || '') ? item.image : '', external:true});
}
const modules = Object.fromEntries([...catalog, library].map(m => [m.id, m]));
const key = 'mylife.workspace.v1';
let state;
try { state = restore(window.MyLife?.panel() || localStorage.getItem(key)); } catch { state = restore(null); }
const pin = window.MyLife?.takePin?.();
if (pin && modules[pin] && state.panel.length < limit) {
    state = configure(state, 'add', pin);
    MyLife.save(JSON.stringify(state), 'add', pin);
}
let temporaryModule=window.MyLife?.takeModule?.() || "";
const trail = [];
const screen = document.querySelector('#screen');
function badge(m) { return `<span class="badge ${m.color}">${icon(m.id)}</span>`; }
function control(action, m, label, disabled = false) {
    return `<button data-action="${action}" data-id="${m.id}" aria-label="${label} · ${m.name}" title="${label}" ${disabled ? 'disabled' : ''}>${icon(action)}</button>`;
}
function row(m, controls) {
    return `<div class="row">${badge(m)}<div class="label"><strong>${m.name}</strong><small>${m.detail}</small></div>${controls}</div>`;
}
function overview() {
    return '<div class="today-title"><h1>Сегодня</h1><button class="pill" data-open="library">Настроить панель</button></div><div id="day-summary"><p>Загружаем дела…</p></div>';
}
function libraryScreen() {
    const available = catalog.filter(m => !state.panel.includes(m.id));
    return `<h1>Библиотека</h1>${window.MyLife ? '<button class="pill" data-tool="catalog">Каталог модулей</button>' : ''}<div class="section"><h2>На панели</h2><span>${state.panel.length} из 6</span></div>
    <div class="preview" aria-label="Предпросмотр панели">${preview(state.panel)}</div><p>Перетащите значок, чтобы изменить порядок.</p>
    <div class="list">${state.panel.map((id, i) => {const m = modules[id]; return row(m,
        control('up', m, 'Переместить выше', i === 0) + control('down', m, 'Переместить ниже', i === state.panel.length - 1) + control('remove', m, 'Убрать с панели'));}).join('') || '<p>Выберите первый модуль ниже.</p>'}</div>
    <div class="section"><h2>Доступные модули</h2></div>${state.panel.length === limit ? '<p>Панель заполнена. Уберите один модуль, чтобы добавить другой.</p>' : ''}
    <div class="list">${available.map(m => row(m, control('add', m, 'Добавить на панель', state.panel.length >= limit))).join('')}</div>
    ${window.MyLife ? '<div class="section"><h2>Приложение</h2></div><div class="list tools"><button data-tool="updates">Обновления MyLife</button><button data-tool="history">Журнал панели</button><button data-backups>Резервные копии</button></div>' : ''}`;
}
function tab(m) {
    return `<button data-open="${m.id}" aria-label="${m.name}" ${state.active === m.id ? 'aria-current="page"' : ''}><span>${icon(m.id)}</span><small>${m.name}</small></button>`;
}
function render(action = '', moduleId = '') {
    const m = modules[state.active];
    if (m === library) screen.innerHTML = libraryScreen();
    else if (m.id === 'overview') { screen.innerHTML = overview(); window.refreshToday(); }
    else if (m.external) screen.innerHTML = `<h1>${m.name}</h1><p>Открытие модуля…</p>`;
    else screen.innerHTML = `<h1>${m.name}</h1><article class="empty">${badge(m)}<h2>${m.empty}</h2><p>${m.detail}</p></article>`;
    document.querySelector('#tabs').innerHTML = state.panel.map(id => tab(modules[id])).join('');
    document.querySelector('#fixed').innerHTML = tab(library);
    displayCurrentModule();
    document.querySelector('time').textContent = new Intl.DateTimeFormat('ru', {day:'numeric', month:'long', weekday:'short'}).format(new Date());
    try {
        const raw = JSON.stringify(state);
        if (window.MyLife) {
            if (!MyLife.save(raw, action, moduleId)) throw Error('save');
        } else localStorage.setItem(key, raw);
    } catch { document.querySelector('#status').textContent = 'Хранилище недоступно'; }
}
function displayCurrentModule() {
    window.MyLife?.displayModule?.(temporaryModule || (modules[state.active]?.external ? state.active : ''), Math.ceil(document.querySelector('footer').getBoundingClientRect().height));
}
window.addEventListener('resize', displayCurrentModule);
window.openTodayModule=id=>{temporaryModule=id;displayCurrentModule();};
function openScreen(id) {
    temporaryModule="";
    state.active = id;
    render();
    document.querySelector('#scroll').scrollTop = 0;
    const heading = screen.querySelector('h1');
    heading.tabIndex = -1;
    heading.focus({preventScroll:true});
}
window.goBack = () => {
    if(temporaryModule){temporaryModule="";render();return true;}
    if(screen.querySelector('[data-return]')) {render();return true;}
    while (trail.length) {
        const id = trail.pop();
        if (id !== state.active && (id === library.id || state.panel.includes(id))) { openScreen(id); return true; }
    }
    return false;
};
document.addEventListener('click', event => {
    const button = event.target.closest('button');
    if (!button) return;
    if(button.hasAttribute('data-backups')) {
        screen.innerHTML='<h1>Резервные копии</h1><p>Файл содержит настройки, журнал и личные записи модулей.</p><div class="list tools"><button data-tool="export">Сохранить копию</button><button data-tool="import">Выбрать файл для восстановления</button><button data-return>В библиотеку</button></div>';
        return;
    }
    if(button.hasAttribute('data-return')) {render();return;}
    if (button.dataset.tool && window.MyLife) MyLife.open(button.dataset.tool);
    const {open, action, id} = button.dataset;
    if(open && temporaryModule && open===state.active){openScreen(open);return;}
    if (open && open !== state.active) { trail.push(state.active); openScreen(open); }
    if (action) {
        state = configure(state, action, id);
        render(action, id);
        const next = screen.querySelector(`button[data-id="${id}"][data-action="${action}"]:not(:disabled)`) ||
            screen.querySelector(`button[data-id="${id}"]:not(:disabled)`);
        if (next) next.focus({preventScroll:true});
        document.querySelector('#status').textContent = 'Панель обновлена. Модулей ' + state.panel.length;
    }
});
render();

function preview(panel) {
    return Array.from({length:6},(_,i)=>panel[i]
        ? `<span data-handle="${panel[i]}" aria-label="${modules[panel[i]].name}">${icon(panel[i])}</span>`
        : '<span class="vacant"></span>').join('')+'<span aria-label="Библиотека">'+icon('library')+'</span>';
}
let drag=null;
screen.addEventListener('pointerdown',event=>{
    const handle=event.target.closest('[data-handle]');
    if(!handle || drag) return;
    const box=handle.parentElement;
    box.setPointerCapture(event.pointerId);
    drag={box,pointer:event.pointerId,id:handle.dataset.handle,original:state,draft:state};
});
screen.addEventListener('pointermove',event=>{
    if(!drag || event.pointerId!==drag.pointer) return;
    const slot=document.elementFromPoint(event.clientX,event.clientY)?.closest('[data-handle]');
    if(!slot || slot.parentElement!==drag.box) return;
    drag.draft=reorder(drag.draft,drag.id,drag.draft.panel.indexOf(slot.dataset.handle));
    drag.box.innerHTML=preview(drag.draft.panel);
});
function endDrag(event) {
    if(!drag || event.pointerId!==drag.pointer) return;
    const {box,id,original,draft}=drag;
    drag=null;
    if(state!==original || event.type!=='pointerup' || !box.contains(document.elementFromPoint(event.clientX,event.clientY))) {
        box.innerHTML=preview(state.panel);return;
    }
    try {
        const raw=JSON.stringify(draft);
        if(window.MyLife) { if(!MyLife.save(raw,'move',id)) throw Error(); }
        else localStorage.setItem(key,raw);
        state=draft;
        render();
    } catch {box.innerHTML=preview(state.panel);box.nextElementSibling.textContent='Не удалось сохранить порядок вкладок';}
}
for(const type of ['pointerup','pointercancel','lostpointercapture']) screen.addEventListener(type,endDrag);
