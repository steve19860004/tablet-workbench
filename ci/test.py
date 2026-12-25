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

sh('am start -n tw.local.workbench/.MainActivity'); time.sleep(5)
tap('啟用工作台'); time.sleep(2)
sh('am start -a android.settings.SETTINGS'); time.sleep(3)
sh('am start -a android.intent.action.MAIN -c android.intent.category.APP_CALENDAR'); time.sleep(3)
sh('am start -a android.intent.action.MAIN -c android.intent.category.APP_CONTACTS'); time.sleep(4)
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(.6); shot('04_opening'); time.sleep(6); shot('05_open'); tasks('打開後')
tap('Settings'); time.sleep(.1); shot('06_swapping'); time.sleep(2); shot('07_swapped'); tasks('換位後'); ime('換位後')
mx=1500; my=800
swipe(mx,1100,mx,500,300); time.sleep(2); shot('08_scrolled')
tap('Contacts'); time.sleep(2)
b=box('Contacts'); print('contacts',b)
W=b[2]-b[0] if b else 2000; L=b[0] if b else 500; T=b[1] if b else 80
sh(f'input tap {L+500} {T+130}'); time.sleep(3); shot('09_typing'); ime('點搜尋')
sh('input keyevent --longpress 0'); 
# 直接點螢幕鍵盤上的位置兩下，看鍵盤會不會收起來
sh(f'input tap {L+W//2} {T+1150}'); time.sleep(1); sh(f'input tap {L+W//3} {T+1150}'); time.sleep(2); shot('10_typed'); ime('打字後')
swipe(5,800,500,800,150); time.sleep(2); shot('11_back'); ime('返回後')
tap('加入 App'); time.sleep(3); shot('12_picker')
tap('Clock'); time.sleep(5); shot('13_added'); tasks('加時鐘')
b=box('Settings')
if b: x,y=mid(b); swipe(x,y,x-300,y,150); time.sleep(3); shot('14_removed'); tasks('移除設定')
b=box('Contacts')
if b: x,y=mid(b); swipe(x,y,x,y,900); time.sleep(1.5); shot('15_menu'); sh('input keyevent 4'); time.sleep(1)
tap('主視窗選單'); time.sleep(1.5); tap('小窗改放上面'); time.sleep(3); shot('16_top')
tap('主視窗選單'); time.sleep(1.5); tap('小窗改放左邊'); time.sleep(2)
sh('settings put system accelerometer_rotation 0; settings put system user_rotation 1'); time.sleep(5); shot('17_portrait')
sh('settings put system user_rotation 0'); time.sleep(5); shot('18_landscape')
sh('input keyevent 3'); time.sleep(3); shot('19_home'); tasks('按首頁')
x,y=corner(); swipe(x,y,x-300,y-200); time.sleep(4); shot('20_again'); tasks('再滑進來')
b=box('Clock'); print('clock',b)
if b: swipe(b[2]-25,b[3]-25,b[2]+20,b[3]+60,200); time.sleep(.3); shot('21_exiting'); time.sleep(3); shot('22_exit'); tasks('退出後')
