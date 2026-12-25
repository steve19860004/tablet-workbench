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
sh('pm grant com.google.android.youtube android.permission.POST_NOTIFICATIONS')
print(sh('am start -a android.intent.action.VIEW -d "https://www.youtube.com/watch?v=aqz-KE-bpKQ" -p '+Y)); time.sleep(25); shot('01_youtube'); media('全螢幕')
sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%C); time.sleep(10); media('離開YT後')
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(12); order('打開後'); shot('02_open'); media('剛打開')
ptap(Y); time.sleep(6); shot('03_ytmain'); media('YT 主位')
m=lay()[Y]; 
if '--' : sh(f'input -d 0 tap {(m[0]+m[2])//2} {m[1]+400}'); time.sleep(3); shot('04_yttap'); media('點一下')
ptap(C); time.sleep(3); media('換到小窗')
bad=0
for n in range(8):
    who=C if n%2==0 else D
    if n: ptap(who); time.sleep(1.5 if n<4 else .4)
    m=lay()[who]; sh(f'input -d 0 tap {m[0]+400} {m[1]+60}'); time.sleep(3); r=kb(); print('⌨',n,who,r,flush=True)
    if not r[0]: bad+=1; shot('kb_fail_%d'%n)
    else:
        swipe(3,800,500,800,150); time.sleep(1.5)
print('⌨ 沒出現',bad,'/ 8'); media('打字後')
for k in range(12): time.sleep(15); media('小窗 %d 秒'%((k+1)*15))
shot('05_after'); sh('input keyboard -d 0 keyevent 3'); time.sleep(3); media('回桌面')
for k in range(5): time.sleep(15); media('桌面 %d 秒'%((k+1)*15))
print(subprocess.run("adb logcat -d -b events | grep -iE 'am_freeze|am_kill|am_anr|wm_pause_activity|wm_stop_activity|wm_on_top_resumed' | tail -60",shell=True,capture_output=True,text=True).stdout)
print(subprocess.run("adb logcat -d | grep -iE 'Ignoring (show|hide)|requestAudioFocus|abandonAudioFocus|not served|InputMethodManagerService.*(W|E) ' | tail -60",shell=True,capture_output=True,text=True).stdout)
