package com.toolhelper.appupdate;

import java.util.concurrent.locks.ReentrantReadWriteLock;
import org.springframework.stereotype.Component;

/** 在检查活动会话到服务退出期间，暂停接收其他业务请求。 */
@Component
public class AppUpdateMaintenance {
    private final ReentrantReadWriteLock admission = new ReentrantReadWriteLock();
    private volatile boolean committed;

    public boolean enterRequest() {
        if (committed || !admission.readLock().tryLock()) return false;
        if (!committed) return true;
        leaveRequest();
        return false;
    }

    public void leaveRequest() { admission.readLock().unlock(); }
    boolean begin() { return !committed && admission.writeLock().tryLock(); }
    void commit() { committed = true; }
    void end() { admission.writeLock().unlock(); }
}
