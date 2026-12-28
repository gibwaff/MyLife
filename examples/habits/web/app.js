const $ = id => document.getElementById(id);
const days = ['Вс','Пн','Вт','Ср','Чт','Пт','Сб'];
const dates = habitCalendar.week(new Date());
let selected = 6;
let habits = [];
let removing = null;
let busy = false;
let ready = false;
const make = (tag,text) => { const el=document.createElement(tag); el.textContent=text; return el; };
function action(text,fn,label) {
    const button=make('button',text);
    if(label) button.setAttribute('aria-label',label);
    button.onclick=fn;
    return button;
}
async function run(fn) {
    if (busy) return;
    busy=true;
    $('message').textContent='';
    try { await fn(); } catch(e) { $('message').textContent=e.message; }
    finally { busy=false; render(); }
}
let wasmWorker;
let revision=0;
function workerMain() {
    let instance;
    self.onmessage=async ({data})=>{
        try {
            if(data.binary) { instance=(await WebAssembly.instantiate(data.binary)).instance; self.postMessage({ready:true}); }
            else self.postMessage({revision:data.revision, counts:data.rows.map(row=>instance.exports.streak(...row))});
        } catch { self.postMessage({failed:true}); }
    };
}
function stopWasm() {
    wasmWorker?.terminate(); wasmWorker=null; $('wasm').checked=false;
}
$('wasm').onchange=async()=>{
    if (!$('wasm').checked) { stopWasm(); render(); return; }
    $('wasm').disabled=true;
    const url=URL.createObjectURL(new Blob(['('+workerMain.toString()+')()'],{type:'text/javascript'}));
    let timer;
    function failed() {
        clearTimeout(timer); stopWasm(); $('wasm').disabled=false;
        $('message').textContent='WebAssembly недоступен. Статистика рассчитана на JavaScript.';
    }
    try {
        const response=await fetch('logic.wasm');
        if(!response.ok) throw Error();
        const binary=await response.arrayBuffer();
        wasmWorker=new Worker(url); wasmWorker.onerror=failed;
        wasmWorker.onmessage=({data})=>{
            if(data.failed) { failed(); return; }
            if(data.ready) { clearTimeout(timer); $('wasm').disabled=false; render(); return; }
            if(data.revision===revision) document.querySelectorAll('.streak').forEach((el,i)=>el.textContent='Серия за неделю: '+data.counts[i]);
        };
        timer=setTimeout(failed,3000);
        wasmWorker.postMessage({binary},[binary]);
    } catch { failed(); } finally { URL.revokeObjectURL(url); }
};
window.addEventListener('pagehide',stopWasm);
function render() {
    const date=dates[selected], key=habitCalendar.dayKey(date);
    const scheduled=habits.filter(h=>h.start<=key && h.days.includes(date.getDay()));
    $('days').replaceChildren(...dates.map((d,i)=>{
        const btn=action(days[d.getDay()],()=>{selected=i;removing=null;render();},d.toLocaleDateString('ru'));
        btn.append(make('b',d.getDate()));
        btn.setAttribute('aria-pressed',String(i===selected));
        return btn;
    }));
    $('date').textContent=date.toLocaleDateString('ru',{day:'numeric',month:'long'});
    $('summary').textContent='Выполнено за день: '+scheduled.filter(h=>h.marks.includes(key)).length+' из '+scheduled.length;
    $('items').replaceChildren();
    if(!habits.length) $('items').append(make('p',ready?'Создайте первую привычку и выберите дни недели.':'Загрузка привычек…'));
    for (const h of habits) {
        const card=make('article',''); card.className='habit';
        const info=make('div',''), actions=make('div',''); actions.className='actions';
        info.append(make('strong',h.name),make('small',h.days.map(i=>days[i]).join(' · ')));
        const masks=habitCalendar.masks(h,dates);
        const value=make('small','Серия за неделю: '+habitCalendar.streak(...masks)); value.className='streak'; info.append(value);
        if (removing===h.id) {
            actions.append(action('Удалить',()=>run(async()=>{
                await moduleStorage.delete(h.id); habits=habits.filter(x=>x.id!==h.id); removing=null;
            })),action('Отмена',()=>{removing=null;render();}));
        } else {
            const marked=h.marks.includes(key);
            const toggle=action(marked?'✓':'○',()=>run(async()=>{
                const updated={...h,marks:marked?h.marks.filter(x=>x!==key):[...h.marks,key]};
                await moduleStorage.put(h.id,updated);
                habits[habits.indexOf(h)]=updated;
            }),marked?'Снять отметку':'Отметить выполнение');
            toggle.disabled=!scheduled.includes(h);
            toggle.setAttribute('aria-pressed',String(marked));
            actions.append(toggle,action('×',()=>{removing=h.id;render();},'Удалить привычку '+h.name));
        }
        card.append(info,actions); $('items').append(card);
    }
    revision++;
    if(wasmWorker && !$('wasm').disabled) wasmWorker.postMessage({revision,rows:habits.map(h=>habitCalendar.masks(h,dates))});
    $('new').disabled=!ready;
}
for(const day of [1,2,3,4,5,6,0]) {
    const label=make('label',days[day]), input=document.createElement('input');
    input.type='checkbox'; input.value=String(day); input.checked=true; label.prepend(input); $('schedule').append(label);
}
$('new').onclick=()=>{$('editor').hidden=false;$('name').focus();};
$('cancel').onclick=()=>{$('editor').hidden=true;};
$('editor').onsubmit=event=>{
    event.preventDefault();
    run(async()=>{
        const name=$('name').value.trim(), schedule=[...$('schedule').querySelectorAll(':checked')].map(e=>Number(e.value));
        if(!name || !schedule.length) throw Error('Укажите название и хотя бы один день недели');
        const h={id:crypto.randomUUID(),name,days:schedule,start:habitCalendar.dayKey(dates[selected]),marks:[]};
        await moduleStorage.put(h.id,h); habits.push(h); $('editor').reset(); $('editor').hidden=true;
        $('schedule').querySelectorAll('input').forEach(el=>el.checked=true);
    });
};
run(async()=>{
    let after='';
    for (;;) {
        const keys=await moduleStorage.list(after,40);
        for (const key of keys) {
            const h=await moduleStorage.get(key);
            if(h && h.id===key && Array.isArray(h.days) && Array.isArray(h.marks)) habits.push(h);
            await new Promise(resolve=>setTimeout(resolve,12));
        }
        if(keys.length<40) break;
        after=keys[keys.length-1];
    }
    ready=true;
});