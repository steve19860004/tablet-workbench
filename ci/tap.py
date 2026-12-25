import subprocess,re,sys,time
def sh(*a): return subprocess.run(['adb','shell',*a],capture_output=True,text=True).stdout
for _ in range(4):
    sh('uiautomator','dump','/sdcard/u.xml'); x=sh('cat','/sdcard/u.xml')
    ms=[n for n in re.findall(r'<node[^>]*>',x) if f'text="{sys.argv[1]}"' in n or f'content-desc="{sys.argv[1]}"' in n]
    if ms:
        n=ms[-1]; l,t,r,b=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())
        print('tap',(l+r)//2,(t+b)//2); sh('input','tap',str((l+r)//2),str((t+b)//2)); break
    time.sleep(1)
else: print('找不到',sys.argv[1]); print(x[:3000])
