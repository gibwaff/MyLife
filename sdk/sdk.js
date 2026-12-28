(() => {
    const host = window.ModuleHost;
    const pending = new Map();
    const memory = new Map();
    const preview = !host && ['localhost','127.0.0.1'].includes(location.hostname);
    let next = 0;
    if (host) host.onmessage = event => {
        const response = JSON.parse(event.data);
        const request = pending.get(response.requestId);
        if (!request) return;
        clearTimeout(request.timer);
        pending.delete(response.requestId);
        if (response.error) request.reject(Object.assign(new Error(response.error.message), {code:response.error.code}));
        else request.resolve(response.result);
    };
    async function call(method, params) {
        if (preview) {
            if (method === 'storage.list') return [...memory.keys()].sort().filter(k => k > params.after).slice(0,params.limit);
            if (method === 'storage.get') return structuredClone(memory.get(params.key) ?? null);
            if (method === 'storage.put') memory.set(params.key, structuredClone(params.value));
            if (method === 'storage.delete') memory.delete(params.key);
            return true;
        }
        if (!host) throw Error('Откройте модуль в MyLife');
        if (pending.size >= 16) throw Error('Дождитесь завершения запросов');
        const requestId = ++next;
        const raw = JSON.stringify({requestId,method,params});
        return new Promise((resolve,reject) => {
            const timer = setTimeout(() => { pending.delete(requestId); reject(Error('Нет ответа приложения')); },8000);
            pending.set(requestId,{resolve,reject,timer});
            host.postMessage(raw);
        });
    }
    window.moduleStorage = Object.freeze({
        get: key => call('storage.get',{key}), put: (key,value) => call('storage.put',{key,value}),
        delete: key => call('storage.delete',{key}),
        list: (after='',limit=50) => call('storage.list',{after,limit})
    });
})();