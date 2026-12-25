import subprocess,re,time
def sh(c): return subprocess.run(['adb','shell',c],capture_output=True,text=True).stdout
def shot(n): open(f'shots/{n}.png','wb').write(subprocess.run(['adb','exec-out','screencap','-p'],capture_output=True).stdout); print('##',n,flush=True)
def box(name):
    for _ in range(3):
        sh('uiautomator dump /sdcard/u.xml'); x=sh('cat /sdcard/u.xml')
        ms=[n for n in re.findall(r'<node[^>]*>',x) if f'text="{name}"' in n or f'content-desc="{name}"' in n]
        if ms: return list(map(int,re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',ms[-1]).groups()))
        time.sleep(1)
    print('找不到',name); print(re.findall(r'(?:text|content-desc)="([^"]+)"',x)[:40]); return None
def mid(b): return (b[0]+b[2])//2,(b[1]+b[3])//2
def tap(name):
    b=box(name)
    if b: x,y=mid(b); print('tap',name,x,y); sh(f'input tap {x} {y}')
def corner():
    o=sh('dumpsys window windows'); i=o.find('工作台角落}')
    m=re.search(r'frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]',o[i:]) if i>=0 else None
    return mid(list(map(int,m.groups()))) if m else (2516,1492)
def tasks(tag):
    d='?'; print('--',tag)
    for l in sh('am stack list').splitlines():
        m=re.search(r'displayId=(\d+)',l)
        if 'RootTask' in l and m: d=m[1]
        m=re.search(r'taskId=(\d+): (\S+).*visible=(\w+)',l)
        if m and m[2]!='unknown': print('   display',d,'task',m[1],m[2],'visible',m[3])
def swipe(x1,y1,x2,y2,ms=250): sh(f'input swipe {x1} {y1} {x2} {y2} {ms}')
def ime(tag):
    o=sh('dumpsys input_method'); print('-- 鍵盤',tag,re.findall(r'mInputShown=\w+|mCurTokenDisplayId=\d+',o)[:3],
      [l.strip() for l in sh('dumpsys window displays').splitlines() if 'mCurrentFocus' in l or 'mTopFocusedDisplayId' in l])


def lay():
    o=subprocess.run(['adb','logcat','-d','-s','Workbench:I'],capture_output=True,text=True).stdout
    L=[l for l in o.splitlines() if 'layout ' in l]
    if not L: return {}
    d={}
    for kv in L[-1].split('layout ')[1].strip().split(';'):
        k,v=kv.split('=')
        if v!='none': d[k]=list(map(int,v.split(',')))
    return d
S='com.google.android.apps.messaging'
S2='com.android.settings'; C='com.google.android.contacts'; K='com.google.android.deskclock'; F='com.google.android.documentsui'
def ptap(k):
    b=lay().get(k); print('點',k,b)
    if b: x,y=(b if len(b)==2 else mid(b)); sh(f'input -d 0 tap {x} {y}')
def order(t): print('== 順序',t,lay())

D='com.google.android.dialer'; Y='com.google.android.youtube'
def media(t):
    o=sh('dumpsys media_session'); m=re.findall(r'package=(\S+).*?state=PlaybackState \{state=(\w+)(?:\(\d\))?, position=(\d+)',o,re.S)
    a=sh('dumpsys audio'); f=re.search(r'Audio Focus stack entries.*?:(.*?)\n\s*\n',a,re.S)
    print('♪',t,[x for x in m][:3],'焦點',re.findall(r'pack: (\S+)',f[1])[-2:] if f else None,flush=True)
def kb():
    o=sh('dumpsys input_method'); w=sh('dumpsys window InputMethod')
    return ('mInputShown=true' in o and 'isOnScreen=true' in w and 'isVisible=true' in w, re.findall(r'mCurTokenDisplayId=\d+',o)[:1], re.findall(r'mCurFocusedWindow\S*=\S+ ?\S* ?\S*',o)[:1])

sh('settings put secure show_ime_with_hard_keyboard 1'); sh('settings put system screen_off_timeout 1800000')
sh('am start -n tw.local.workbench/.MainActivity'); time.sleep(5)
tap('啟用工作台'); time.sleep(2)
for p in (K,D): sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%p); time.sleep(8)
V='tw.local.player'
def pl(t):
    o=subprocess.run(['adb','logcat','-d','-s','Player:I'],capture_output=True,text=True).stdout.splitlines()
    st=re.findall(r'state=PlaybackState \{state=(\w+)',(sh('dumpsys media_session').split('package='+V)+[''])[1][:900])[:1]
    w=re.findall(r'mWakefulness=\w+',sh('dumpsys power'))[:1]
    print('♪',t,st,w,'最後事件：',' '.join(o[-1].split()[1:2]+o[-1].split()[6:]) if o else '',flush=True)
sh('am start -n tw.local.player/.P'); time.sleep(8); pl('全螢幕')
sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%C); time.sleep(8); pl('離開後')
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(12); order('打開後'); shot('02_open'); pl('小窗')
bad=0
for n in range(16):
    who=C if n%2==0 else D
    if n: ptap(who); time.sleep(1.5 if n<6 else .5)
    m=lay()[who]; sh(f'input -d 0 tap {m[0]+400} {m[1]+60}'); time.sleep(3); r=kb(); print('⌨',n,who,r[:2],flush=True)
    if not r[0]: bad+=1; shot('kb_fail_%d'%n)
    else:
        if n==3: shot('kb_ok')
        swipe(3,800,500,800,150); time.sleep(1.5)
print('⌨ 沒出現',bad,'/ 16'); pl('打字後')
sh('settings put system screen_off_timeout 30000; svc power stayon false; dumpsys battery unplug'); print(sh('dumpsys power | grep -iE "WAKE_LOCK|mStayOn|mWakefulness="'))
for k in range(12): time.sleep(15); pl('小窗不碰 %d 秒'%((k+1)*15))
shot('05_after'); sh('input keyevent 224'); time.sleep(2); pl('叫醒後')
sh('input keyboard -d 0 keyevent 3'); time.sleep(3); pl('回桌面')
for k in range(6): time.sleep(15); pl('桌面 %d 秒'%((k+1)*15))
print(subprocess.run("adb logcat -d -s Player:I | cut -c7-200",shell=True,capture_output=True,text=True).stdout)

