const el=id=>document.getElementById(id);
const fields=document.querySelector('fieldset');
function localDay(){
    const d=new Date();
    return [d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
}
async function update(action){
    fields.disabled=true;
    el('retry').hidden=true;
    try {
        const date=localDay();
        const key='day.'+date;
        const previous=await moduleStorage.get(key);
        let count=previous?.count ?? 0;
        let goal=previous?.goal ?? await moduleStorage.get('goal') ?? 20;
        if(action){
            if(el('date').dataset.day!==date) throw Error('Наступил новый день. Обновите дневник.');
            goal=el('goal').valueAsNumber;
            count=(action==='add'?count:0)+el('pages').valueAsNumber;
            if(!Number.isInteger(count) || count>99999) throw Error('Максимальный итог — 99 999 страниц.');
            await moduleStorage.put(key,{goal,count});
            el('pages').value='0';
            await moduleStorage.put('goal',goal);
        }
        const summary='Прочитано '+count+' из '+goal+' страниц';
        await moduleStorage.put('mylife.today',{date,title:'Чтение сегодня',summary});
        el('date').dataset.day=date;
        el('date').textContent=new Date(date+'T12:00:00').toLocaleDateString('ru',{month:'long',day:'numeric'});
        el('goal').value=goal;
        el('total').textContent=summary;
        el('status').textContent=action?'Сохранено':'';
        fields.disabled=false;
    } catch(error){
        el('status').textContent=error.message;
        el('retry').hidden=false;
    }
}
el('reading').onsubmit=event=>{
    event.preventDefault();
    if(!fields.disabled) update(event.submitter?.value || 'add');
};
el('retry').onclick=()=>update();
update();
