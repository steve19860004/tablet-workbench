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
def ime_log(t0):
    o=subprocess.run(['adb','logcat','-d','-T',t0],capture_output=True,text=True).stdout
    for l in o.splitlines():
        if re.search(r'ImeTracker|InputMethodManager|mImeWindow|ShowSoftInput|ime_|InsetsController.*ime',l) and not re.search('StatusIcon|Stylus|SystemServerTiming',l): print('      ',l[6:18],l[31:230])
def kbtest(name,rng,verbose):
    bad=0; late=0
    for n in range(rng):
        who=C if n%2==0 else D
        t0=sh("date '+%m-%d %H:%M:%S.000'").strip()
        ptap2(who); time.sleep(1.5 if n%4<2 else .4)
        m=lay()[who]; sh(f'input -d 0 tap {m[0]+400} {m[1]+60}'); time.sleep(3); r=kb()
        if not r[0]:
            time.sleep(4); r2=kb(); bad+=1; late+=r2[0]
            print('⌨✗',name,n,who.split('.')[-1],'晚點出現' if r2[0] else '一直沒出現',r[1],flush=True)
            if verbose and bad<=3: ime_log(t0); shot('%s_%d'%(name,n))
        elif verbose and n==5: print('⌨✓ 正常的樣子'); ime_log(t0)
        if kb()[0]: swipe(3,800,500,800,150); time.sleep(1.5)
    print('⌨ 結果',name,'沒出現',bad,'/',rng,'其中晚點出現',late,flush=True)
def ptap2(k):
    d=lay(); b=d.get(k)
    if b and b[0]<100: x,y=mid(b); sh(f'input -d 0 tap {x} {y}')

A='tw.local.player'; B='tw.local.player2'
def st(t):
    o=sh('dumpsys media_session'); r={}
    for p in (A,B):
        x=re.search(r'package='+re.escape(p)+r'\n.*?state=PlaybackState \{state=(\w+)',o,re.S); r[p[9:]]=x[1] if x else None
    print('♪',t,r,'開關:',sh('settings get system multi_audio_focus_enabled').strip(),flush=True); return r
def press(): m=lay(); b=m[next(iter(m))]; x,y=mid(b); sh(f'input -d 0 tap {x} {y}'); time.sleep(3)
def menu(n): ptap('bar'); time.sleep(1.5); b=lay()['bar']; sh(f'input -d 0 tap {b[0]} {b[1]+26+50+100*n}'); time.sleep(2.5)
sh(f'am start -n {A}/tw.local.player.P'); time.sleep(6); st('開工作台之前'); sh(f'am start -n {B}/tw.local.player.P'); time.sleep(6)
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(12); order('打開後'); st('打開後')
ptap('bar'); time.sleep(1.5); shot('10_menu'); sh('input -d 0 tap 2300 1400'); time.sleep(1)
press(); time.sleep(8); st('① 開關關著，點2播放：1 應該被停掉')
menu(3); shot('11_on'); time.sleep(3); st('② 打開「可以同時播放」'); print(sh('dumpsys audio | grep -i "Multi Audio Focus enabled"').strip())
press(); time.sleep(6); st('③ 點2播放'); ptap(A); time.sleep(2); press(); time.sleep(8); st('④ 換1按播放：都要在播'); ptap(B); time.sleep(2); press(); time.sleep(8); st('⑤ 換回2按播放：都要在播')
time.sleep(20); st('⑥ 20 秒後'); ptap('bar'); time.sleep(1.5); shot('11b_menu'); sh('input -d 0 tap 2300 1400'); time.sleep(1)
b=lay(); b=b[next(iter(b))]; swipe(b[2]-25,b[3]-25,b[2]+20,b[3]+60,120); time.sleep(6); st('⑦ 退出後'); shot('12_exit'); tasksz=tasks('退出後')
sh(f'am force-stop {A}; am force-stop {B}'); 
sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%C); time.sleep(8); x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(12); order('鍵盤測試前')
if D not in lay():
    ptap('plus'); time.sleep(4); sh('input -d 0 tap 1280 257'); time.sleep(3); sh('input keyboard -d 0 text phone'); time.sleep(2); sh('input keyboard -d 0 keyevent 66'); time.sleep(6); order('加電話')
sh(f'am force-stop {A}; am force-stop {B}'); time.sleep(5)
kbtest('novideo',10,False)
print(subprocess.run("adb logcat -d -s Player:I | cut -c7-200 | tail -60",shell=True,capture_output=True,text=True).stdout)
sh('am start -n tw.local.workbench/.MainActivity'); time.sleep(3); shot('20_main')
