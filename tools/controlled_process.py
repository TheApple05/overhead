"""Own only a launched process and its descendants; never search or kill by executable name."""
import ctypes
import os
import signal
import subprocess
import time


class WindowsJob:
    def __init__(self):
        from ctypes import wintypes as w
        size = ctypes.c_size_t
        class Limits(ctypes.Structure):
            _fields_ = [('processTime', ctypes.c_int64), ('jobTime', ctypes.c_int64), ('flags', w.DWORD),
                        ('minWorkingSet', size), ('maxWorkingSet', size), ('activeLimit', w.DWORD),
                        ('affinity', size), ('priority', w.DWORD), ('scheduling', w.DWORD)]
        class Io(ctypes.Structure):
            _fields_ = [(name, ctypes.c_uint64) for name in ('readOps', 'writeOps', 'otherOps', 'readBytes', 'writeBytes', 'otherBytes')]
        class Extended(ctypes.Structure):
            _fields_ = [('basic', Limits), ('io', Io), ('processMemory', size), ('jobMemory', size),
                        ('peakProcessMemory', size), ('peakJobMemory', size)]
        class Accounting(ctypes.Structure):
            _fields_ = [(name, ctypes.c_int64) for name in ('user', 'kernel', 'periodUser', 'periodKernel')] + [
                ('pageFaults', w.DWORD), ('total', w.DWORD), ('active', w.DWORD), ('terminated', w.DWORD)]
        self.accounting = Accounting
        self.api = ctypes.WinDLL('kernel32', use_last_error=True)
        self.api.CreateJobObjectW.argtypes = [ctypes.c_void_p, w.LPCWSTR]; self.api.CreateJobObjectW.restype = w.HANDLE
        self.api.SetInformationJobObject.argtypes = [w.HANDLE, ctypes.c_int, ctypes.c_void_p, w.DWORD]
        self.api.AssignProcessToJobObject.argtypes = [w.HANDLE, w.HANDLE]
        self.api.QueryInformationJobObject.argtypes = [w.HANDLE, ctypes.c_int, ctypes.c_void_p, w.DWORD, ctypes.c_void_p]
        self.api.TerminateJobObject.argtypes = [w.HANDLE, w.UINT]
        self.api.CloseHandle.argtypes = [w.HANDLE]
        self.api.CreateToolhelp32Snapshot.argtypes = [w.DWORD, w.DWORD]; self.api.CreateToolhelp32Snapshot.restype = w.HANDLE
        self.api.OpenThread.argtypes = [w.DWORD, w.BOOL, w.DWORD]; self.api.OpenThread.restype = w.HANDLE
        self.api.ResumeThread.argtypes = [w.HANDLE]; self.api.ResumeThread.restype = w.DWORD
        self.handle = self.api.CreateJobObjectW(None, None)
        if not self.handle:
            raise OSError('Cannot create owned process job')
        limits = Extended(); limits.basic.flags = 0x2000  # JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
        if not self.api.SetInformationJobObject(self.handle, 9, ctypes.byref(limits), ctypes.sizeof(limits)):
            self.api.CloseHandle(self.handle); self.handle = None
            raise OSError('Cannot configure owned process job')

    def assign(self, process):
        if not self.api.AssignProcessToJobObject(self.handle, int(process._handle)):
            raise OSError('Cannot attach the launched process to its owned job')

    def resume(self, process):
        from ctypes import wintypes as w
        class Thread(ctypes.Structure):
            _fields_ = [('size', w.DWORD), ('usage', w.DWORD), ('thread', w.DWORD),
                        ('owner', w.DWORD), ('priority', w.LONG), ('delta', w.LONG), ('flags', w.DWORD)]
        self.api.Thread32First.argtypes = [w.HANDLE, ctypes.POINTER(Thread)]
        self.api.Thread32Next.argtypes = [w.HANDLE, ctypes.POINTER(Thread)]
        snapshot = self.api.CreateToolhelp32Snapshot(0x4, 0)  # Thread IDs only; only our owned PID may match.
        if snapshot in (None, w.HANDLE(-1).value):
            raise OSError('Cannot find the suspended owned process thread')
        threads = []
        try:
            entry = Thread(); entry.size = ctypes.sizeof(entry)
            more = self.api.Thread32First(snapshot, ctypes.byref(entry)); scanned = 0
            while more:
                scanned += 1
                if scanned > 65536:
                    raise OSError('Owned-thread inspection exceeded its bound')
                if entry.owner == process.pid:
                    threads.append(entry.thread)
                more = self.api.Thread32Next(snapshot, ctypes.byref(entry))
        finally:
            self.api.CloseHandle(snapshot)
        # CREATE_SUSPENDED prevents Java code and encoder children before job assignment.
        if len(threads) != 1:
            raise OSError('Expected exactly one suspended primary thread in the owned process')
        thread = self.api.OpenThread(0x2, False, threads[0])
        if not thread:
            raise OSError('Cannot open the suspended owned process thread')
        try:
            if self.api.ResumeThread(thread) != 1:
                raise OSError('Cannot resume the owned process after job assignment')
        finally:
            self.api.CloseHandle(thread)

    def active(self):
        info = self.accounting()
        if not self.api.QueryInformationJobObject(self.handle, 1, ctypes.byref(info), ctypes.sizeof(info), None):
            raise OSError('Cannot query the owned process job')
        return info.active > 0

    def terminate(self):
        if self.handle and not self.api.TerminateJobObject(self.handle, 1):
            raise OSError('Cannot terminate the owned process job')

    def close(self):
        if self.handle:
            try:
                return self.active()
            finally:
                self.api.CloseHandle(self.handle); self.handle = None
        return False


class ProcessOwner:
    def __init__(self, windows=None, job_factory=WindowsJob, popen=None, signal_group=None,
                 clock=None, sleeper=None):
        self.windows = os.name == 'nt' if windows is None else windows
        self.job = job_factory() if self.windows else None
        self.popen = popen or subprocess.Popen
        self.signal_group = signal_group or getattr(os, 'killpg', None)
        self.process = None
        self.clock = clock or time.monotonic
        self.sleeper = sleeper or time.sleep
        self.closed = False

    def start(self, command, **kwargs):
        if self.windows:
            kwargs['creationflags'] = 0x00000004 | 0x00000200 | 0x08000000  # suspended, own group, no extra console
        else:
            kwargs['start_new_session'] = True
        self.process = self.popen(command, **kwargs)
        if self.job:
            try:
                self.job.assign(self.process)
                self.job.resume(self.process)
            except OSError:
                self.process.terminate()
                try: self.process.wait(timeout=10)
                except subprocess.TimeoutExpired: self.process.kill(); self.process.wait(timeout=10)
                raise
        return self.process

    def group_alive(self):
        try:
            self.signal_group(self.process.pid, 0)
            return True
        except ProcessLookupError:
            return False

    def stop(self):
        if self.process is None:
            return False
        active = self.job.active() if self.job else self.group_alive()
        if not active:
            return False
        if self.job:
            self.job.terminate()
        else:
            self.signal_group(self.process.pid, signal.SIGTERM)
        try:
            self.process.wait(timeout=10)
        except subprocess.TimeoutExpired:
            if self.job: self.job.terminate()
            else: self.signal_group(self.process.pid, signal.SIGKILL)
            self.process.wait(timeout=10)
        return True

    def close(self):
        if self.closed:
            return False
        self.closed = True
        if self.job:
            try:
                if self.process is not None and self.process.poll() is not None:
                    # Windows can signal the parent handle before its Job Object
                    # accounting removes that exited process. Give only an exited
                    # parent's job a short bounded chance to settle. A real child
                    # still active afterward is detected by close() and killed.
                    deadline = self.clock() + .25
                    while self.job.active():
                        remaining = deadline - self.clock()
                        if remaining <= 0:
                            break
                        self.sleeper(min(.01, remaining))
            finally:
                reaped = self.job.close()
            return reaped
        if self.process is None or not self.group_alive():
            return False
        # The parent has exited but an owned encoder may remain. Its isolated group is the
        # only target; no global process enumeration or executable-name matching is used.
        self.signal_group(self.process.pid, signal.SIGTERM)
        end = time.monotonic() + 2
        while self.group_alive() and time.monotonic() < end:
            time.sleep(.02)
        if self.group_alive():
            self.signal_group(self.process.pid, signal.SIGKILL)
        return True
