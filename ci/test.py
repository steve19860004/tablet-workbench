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
S=sh('cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.APP_FILES').split()[-1].split('/')[0]; print('S',S)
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
ptap(S); time.sleep(.05); shot('06_swapping'); time.sleep(3); shot('07_swapped'); order('換位後'); ime('換位後')
m=lay().get(S) or [500,100,2500,1500]; mx,my=mid(m)
swipe(mx,my+300,mx,my-300,300); time.sleep(2); shot('08_scrolled')
ptap(C); time.sleep(3); b=lay().get(C) or m; L,T=b[0],b[1]; W=b[2]-b[0]; H=b[3]-b[1]
sh(f'input -d 0 tap {L+500} {T+60}'); time.sleep(4); shot('09_typing'); ime('點搜尋')
sh('input -d 0 tap 1065 1234'); time.sleep(1); sh('input -d 0 tap 860 1234'); time.sleep(1); sh('input -d 0 tap 2100 1234'); time.sleep(2); shot('10_typed'); ime('打字後')
swipe(3,800,500,800,150); time.sleep(2); shot('11_back'); ime('返回後')
swipe(3,800,500,800,150); time.sleep(2); shot('11b_back2'); tasks('返回兩次')
ptap('plus'); time.sleep(5); shot('12_picker')
sh('input -d 0 tap 1860 325'); time.sleep(7); shot('13_added'); order('加 App'); tasks('加 App')
ptap('plus'); time.sleep(4); sh('input -d 0 tap 1474 325'); time.sleep(7); shot('13b_added2'); order('再加一個')
d=lay(); k=list(d)[1]; b=d[k]
if b[0]<100: x,y=mid(b); swipe(x,y,x-300,y,150); time.sleep(3); shot('14_removed'); order('移除設定'); tasks('移除設定')
ptap('plus'); time.sleep(4); sh('input -d 0 tap 697 325'); time.sleep(6); order('第三個')
d=lay(); k=list(d)[1]; b=d[k]
if b[0]<100: x,y=mid(b); swipe(x,y,x,y,900); time.sleep(1.5); shot('15_menu'); sh('input -d 0 tap 2000 1300'); time.sleep(1)
ptap('bar'); time.sleep(1.5); shot('16_mainmenu'); b=lay()['bar']; sh(f'input -d 0 tap {b[0]} {b[1]+176}'); time.sleep(3); shot('16b_top'); order('改上面')
ptap('bar'); time.sleep(1.5); b=lay()['bar']; sh(f'input -d 0 tap {b[0]} {b[1]+176}'); time.sleep(3)
sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(5); shot('17_portrait')
sh('settings put system user_rotation 0'); time.sleep(5); shot('18_landscape')
sh('input keyboard -d 0 keyevent 3'); time.sleep(4); shot('19_home'); tasks('回首頁')
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(4); shot('20_again'); order('再滑進來')
d=lay(); ks=[k for k in d if k not in('plus','bar')]; b=d[ks[0]]; print('主視窗是',ks[0])
swipe(b[2]-25,b[3]-25,b[2]+20,b[3]+60,200); shot('21a'); shot('21b'); shot('21c'); time.sleep(4); shot('22_exit'); tasks('退出後')
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(7); shot('23_third'); order('第三次打開')
# 回桌面後，從桌面點工作台裡的 App，要能正常打開
sh('input keyboard -d 0 keyevent 3'); time.sleep(4); d=lay(); ks=[k for k in d if k not in('plus','bar')]; print('從桌面開',ks[1])
c=sh(f'cmd package resolve-activity --brief -c android.intent.category.LAUNCHER {ks[1]}').split()[-1]
sh(f'am start --display 0 -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n {c}'); time.sleep(4); shot('24_fromhome'); tasks('從桌面開')
