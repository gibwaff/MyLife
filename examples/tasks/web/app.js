const byId=id=>document.getElementById(id);
const tasks=new Map();
let editing=null, removing=null, busy=false;
function el(tag,text){const node=document.createElement(tag);node.textContent=text;return node;}
function action(text,fn){const b=el('button',text);b.onclick=fn;return b;}
function edit(task){
    editing=task?.id || null;
    byId('name').value=task?.name || '';
    byId('due').value=task?.due || '';
    byId('priority').value=task?.priority || 'Обычный';
    byId('steps').value=(task?.steps || []).map(s=>s.title).join('\n');
    byId('editor').hidden=false;
    byId('name').focus();
}
async function run(operation){
    if(busy)return;
    busy=true;byId('status').textContent='';
    try{await operation();}catch(e){byId('status').textContent=e.message;}
    finally{busy=false;render();}
}
async function save(task){
    await moduleStorage.put(task.id,task);
    tasks.set(task.id,task);
}
function render(){
    const filter=byId('filter').value;
    const d=new Date(),today=[d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
    const list=byId('items');list.replaceChildren();
    for(const t of [...tasks.values()].sort((a,b)=>(a.due||'9999').localeCompare(b.due||'9999') || a.name.localeCompare(b.name))){
        const visible={open:!t.done,done:t.done,all:true,late:!t.done && t.due && t.due<today,today:!t.done && t.due===today,high:!t.done && t.priority==='Высокий'};
        if(!visible[filter])continue;
        const card=el('article','');
        card.append(el('h2',t.name),el('small',(t.due?t.due.split('-').reverse().join('.'):'Без срока')+' · '+t.priority+' приоритет'));
        t.steps.forEach((s,i)=>{
            const label=el('label',s.title),box=document.createElement('input');
            box.type='checkbox';box.checked=s.done;
            box.onchange=()=>run(()=>save({...t,steps:t.steps.map((v,j)=>i===j?{...v,done:box.checked}:v)}));
            label.prepend(box);card.append(label);
        });
        const buttons=el('div','');buttons.className='actions';
        if(removing===t.id){
            buttons.append(el('span','Удалить задачу?'),action('Удалить',()=>run(async()=>{
                await moduleStorage.delete(t.id);tasks.delete(t.id);removing=null;
                if(editing===t.id)byId('editor').hidden=true;
            })),action('Отмена',()=>{removing=null;render();}));
        }else buttons.append(action(t.done?'Вернуть':'Завершить',()=>run(()=>save({...t,done:!t.done}))),action('Изменить',()=>edit(t)),action('Удалить',()=>{removing=t.id;render();}));
        card.append(buttons);list.append(card);
    }
    if(!list.children.length)list.append(el('p','Задач для этого фильтра пока нет.'));
}
byId('create').onclick=()=>edit(null);
byId('cancel').onclick=()=>byId('editor').hidden=true;
byId('filter').onchange=render;
byId('editor').onsubmit=event=>{
    event.preventDefault();
    run(async()=>{
        const name=byId('name').value.trim();
        if(!name)throw Error('Введите название задачи');
        const old=tasks.get(editing);
        const previous=(old?.steps || []).slice();
        const steps=byId('steps').value.split('\n').map(s=>s.trim()).filter(Boolean).map(title=>{
            const index=previous.findIndex(s=>s.title===title);
            return index<0?{title,done:false}:previous.splice(index,1)[0];
        });
        await save({id:editing||crypto.randomUUID(),name,due:byId('due').value,priority:byId('priority').value,done:old?.done||false,steps});
        byId('editor').hidden=true;
    });
};
run(async()=>{
    let after='';
    for(;;){
        const keys=await moduleStorage.list(after,40);
        for(const key of keys){
            const task=await moduleStorage.get(key);
            if(task?.id===key && Array.isArray(task.steps)) tasks.set(key,task);
            await new Promise(resolve=>setTimeout(resolve,12));
        }
        if(keys.length<40)break;
        after=keys[keys.length-1];
    }
    byId('create').disabled=false;
});