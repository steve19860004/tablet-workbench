package tw.local.workbench;

import android.view.MotionEvent;
import android.view.Surface;

/** 在 Shizuku（shell 身分）裡執行的幫手。 */
interface IRemote {
    int create(in Surface surface, int w, int h, int dpi) = 1;
    void resize(int displayId, int w, int h, int dpi) = 2;
    void release(int displayId) = 3;
    oneway void touch(int displayId, in MotionEvent e) = 4;
    oneway void key(int displayId, int code) = 5;
    String exec(String cmd) = 6;
    void front(int taskId) = 7;
    void focus(int taskId) = 8;
    void park(int displayId) = 9;
    String report() = 10;
    oneway void focusDisplay(int displayId) = 11;
    /** 回傳改之前的狀態：0 關、1 開、-1 這台不支援 */
    int setMultiAudio(boolean on) = 12;
    void destroy() = 16777114;
}
