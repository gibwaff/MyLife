const habitCalendar = (() => {
    function dayKey(date) {
        return [date.getFullYear(),String(date.getMonth()+1).padStart(2,'0'),String(date.getDate()).padStart(2,'0')].join('-');
    }
    function week(now) {
        return Array.from({length:7},(_,i) => new Date(now.getFullYear(),now.getMonth(),now.getDate()-6+i,12));
    }
    function masks(habit, dates) {
        let scheduled=0, completed=0;
        dates.forEach((date,i) => {
            const key=dayKey(date);
            if (habit.start<=key && habit.days.includes(date.getDay())) scheduled |= 1<<i;
            if (habit.marks.includes(key)) completed |= 1<<i;
        });
        return [scheduled,completed];
    }
    function streak(scheduled, completed) {
        let count=0;
        for(let i=6;i>=0;i--) {
            if (!(scheduled & (1<<i))) continue;
            if (!(completed & (1<<i))) break;
            count++;
        }
        return count;
    }
    return {dayKey,week,masks,streak};
})();
if (typeof module !== 'undefined') module.exports=habitCalendar;