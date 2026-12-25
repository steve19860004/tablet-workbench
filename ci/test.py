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

print(sh('pm list packages | grep -E "deskclock|documentsui|contacts|calculator|messaging"'))
sh('am start -n tw.local.workbench/.MainActivity'); time.sleep(5)
tap('啟用工作台'); time.sleep(2)
sh('settings put secure show_ime_with_hard_keyboard 1'); sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%S); time.sleep(8)
sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%K); time.sleep(8)
sh('monkey -p %s -c android.intent.category.LAUNCHER 1'%C); time.sleep(12); shot('03_before'); tasks('打開前')
x,y=corner(); swipe(x,y,x-300,y-200); shot('04_opening'); shot('04b'); time.sleep(7); shot('05_open'); tasks('打開後'); order('打開後')
ptap('plus'); time.sleep(4); shot('30_picker')
sh('input -d 0 tap 1280 257'); time.sleep(3)
for w in ('phone','map','you'):
    if w!='phone': ptap('plus'); time.sleep(4); sh('input -d 0 tap 1280 257'); time.sleep(3)
    sh('input keyboard -d 0 text '+w); time.sleep(2); sh('input keyboard -d 0 keyevent 66'); time.sleep(6)
order('加滿')
ptap('bar'); time.sleep(2); shot('40_menu'); b=lay()['bar']; sh(f'input -d 0 tap {b[0]} {b[1]+76}'); time.sleep(4); shot('41_full_picker')
sh('input -d 0 tap 1280 257'); time.sleep(3); sh('input keyboard -d 0 text cam'); time.sleep(2); sh('input keyboard -d 0 text l'); sh('input keyboard -d 0 keyevent 67'); sh('input keyboard -d 0 keyevent 67'); sh('input keyboard -d 0 keyevent 67'); time.sleep(1); sh('input keyboard -d 0 text al'); time.sleep(3); shot('42_cal'); sh('input keyboard -d 0 keyevent 66'); time.sleep(6); order('滿了再加')
sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(5)
d=lay(); k=[k for k in d if k not in('plus','bar')][1]; b=d[k]; print('移除',k); x,y=mid(b); swipe(x,y,x-300,y,150); time.sleep(3)
ptap('plus'); time.sleep(4); shot('36_portrait'); sh('input -d 0 tap 800 257'); time.sleep(3); sh('input keyboard -d 0 text you'); time.sleep(3); shot('38_portrait_search'); sh('input -d 0 tap 210 420'); time.sleep(6); shot('39_picked'); order('直放點選結果')
