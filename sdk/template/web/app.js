const note=document.getElementById('note');
const save=document.getElementById('save');
const statusText=document.getElementById('status');
moduleStorage.get('note').then(value=>{note.value=value ?? ''; save.disabled=false;}).catch(e=>statusText.textContent=e.message);
save.onclick=async()=>{
    save.disabled=true;
    try { await moduleStorage.put('note',note.value); statusText.textContent='Сохранено'; }
    catch(e) { statusText.textContent=e.message; }
    finally { save.disabled=false; }
};