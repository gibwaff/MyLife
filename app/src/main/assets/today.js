(() => {
    const groups = [['late','Просрочено'],['today','Задачи на сегодня'],['habits','Привычки']];
    let cards=[];
    let request=0, rows=[], date='', installed=[], undo=null, writing=null, problem='', stamp='';
    const limits=new Map();
    const target=()=>document.getElementById('day-summary');
    const element=(tag,text,cls='')=>{
        const el=document.createElement(tag); el.textContent=text; el.className=cls; return el;
    };
    function button(text,fn){
        const b=element('button',text,'day-button');
        b.onclick=fn;
        return b;
    }
    function clockStamp(){
        const d=new Date();
        return [d.getFullYear(),d.getMonth(),d.getDate(),d.getTimezoneOffset()].join('/');
    }
    function refresh(){
        if(!target() || writing)return;
        stamp=clockStamp();
        rows=[]; problem='';
        if(window.MyLife?.readToday) MyLife.readToday(++request);
        else {date='';installed=[];draw();}
    }
    window.refreshToday=refresh;
    function write(row,desired,isUndo=false){
        if(writing || problem)return;
        writing={row,desired,isUndo,date};
        MyLife.markToday(++request,row.module,row.key,date,desired);
        draw();
    }
    function draw(){
        const root=target();
        if(!root)return;
        const fragment=document.createDocumentFragment();
        if(problem){
            const alert=element('div',problem,'day-notice');alert.setAttribute('role','alert');
            alert.append(button('Обновить',refresh));fragment.append(alert);
        }
        if(undo && undo.date===date){
            const note=element('div','Отметка сохранена','day-notice');note.setAttribute('role','status');
            note.append(button('Отменить',()=>write(undo.row,!undo.desired,true)));fragment.append(note);
        }
        const habits=rows.filter(r=>r.group==='habits');
        const done=habits.filter(r=>r.done).length;
        if(!problem){
            const summary=element('article','','day-card');
            const local=date && new Date(date+'T12:00:00');
            summary.append(element('h2',local?local.toLocaleDateString('ru',{day:'numeric',month:'long'}):'План дня'));
            if(!installed.length){
                summary.append(element('p','Установите «Задачи» или «Привычки», чтобы видеть дела на день.'));
                if(window.MyLife)summary.append(button('Открыть каталог',()=>MyLife.open('catalog')));
            }else{
                summary.append(element('p',rows.length===done?'На сегодня всё выполнено':'Открытых задач: '+(rows.length-habits.length)));
                if(habits.length)summary.append(element('small','Привычки: '+done+' из '+habits.length));
            }
            fragment.append(summary);
        }
        for(const [key,title] of groups){
            const items=rows.filter(r=>r.group===key);
            if(!items.length)continue;
            const section=element('section','','day-group');
            section.append(element('h2',title+' · '+items.length));
            const list=element('div','','list');
            const limit=limits.get(key)||40;
            for(const r of items.slice(0,limit)){
                const line=element('div','','row day-row');
                const label=element('div','','label');
                label.append(element('strong',r.name));
                if(key!=='habits')label.append(element('small',[r.due.split('-').reverse().join('.'),r.priority+' приоритет'].join(' · ')));
                const mark=button(r.done?'✓':'○',()=>write(r,!r.done));
                mark.setAttribute('aria-label',(r.done?'Снять отметку: ':'Выполнить: ')+r.name);
                mark.setAttribute('aria-pressed',String(r.done));
                mark.disabled=!!writing || !!problem;
                line.append(label,mark);list.append(line);
            }
            section.append(list);
            if(items.length>limit)section.append(button('Показать ещё',()=>{limits.set(key,limit+40);draw();}));
            fragment.append(section);
        }
        if(cards.length){
            const section=element('section','','day-group');
            section.append(element('h2','Из модулей'));
            for(const card of cards){
                const link=button('',()=>window.openTodayModule(card.module));
                link.className='provider-card';
                link.append(element('small',card.source),element('strong',card.title),element('span',card.summary));
                section.append(link);
            }
            fragment.append(section);
        }
        root.replaceChildren(fragment);
    }
    window.todayReply=msg=>{
        if(msg.request!==request)return;
        if(msg.event==='saved'){
            undo=writing && !writing.isUndo?writing:null;
            writing=null;
            refresh();return;
        }
        if(msg.event==='error'){writing=null;problem=msg.data;draw();return;}
        if(!target())return;
        if(msg.event==='rows')rows.push(...msg.data);
        if(msg.event==='ready'){
            if(date!==msg.data.date){undo=null;limits.clear();}
            cards=msg.data.cards || [];date=msg.data.date;installed=msg.data.installed;draw();
            const header=document.querySelector('header time');
            if(header)header.textContent=new Date(date+'T12:00:00').toLocaleDateString('ru',{day:'numeric',month:'long',weekday:'short'});
        }
    };
    document.addEventListener('visibilitychange',()=>{if(!document.hidden)refresh();});
    function tick(){
        if(!document.hidden && target() && stamp!==clockStamp())refresh();
        setTimeout(tick,60000-(Date.now()%60000)+50);
    }
    setTimeout(tick,60000-(Date.now()%60000)+50);
})();