// The files of the studio, in memory that every thread of the engine shares,
// so that the app's own reading and writing works on them as it is: libc's
// calls end up here. The page keeps a copy in the browser's storage (files.js),
// a chunk at a time, so a take is safe while it is still being recorded.
//
// A file the page knows of but hasn't brought in yet is fetched the first time
// a thread of the engine opens it; that thread waits. The page's own thread
// can't wait, so what it reads is brought in beforehand.
#include <dirent.h>
#include <emscripten.h>
#include <emscripten/html5.h>
#include <emscripten/threading.h>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>
#include <wasi/api.h>

#include <algorithm>
#include <atomic>
#include <condition_variable>
#include <map>
#include <memory>
#include <mutex>
#include <new>
#include <set>
#include <string>
#include <vector>

namespace {

constexpr int64_t kChunk = 256 * 1024;
constexpr size_t kReserve = 16 << 20;

// malloc, not new: without exceptions even new (std::nothrow) ends the whole
// engine when nothing is left, and a file that doesn't fit is no reason to.
struct Give { void operator()(uint8_t* p) const { free(p); } };
using Chunk = std::unique_ptr<uint8_t, Give>;

int64_t nowMs() { return static_cast<int64_t>(emscripten_date_now()); }

struct Node {
    int id = 0;
    bool dir = false;
    bool here = true;     // the bytes are in memory
    bool failed = false;  // they couldn't be brought in
    bool asset = false;   // comes with the site, never saved
    int64_t size = 0, mtime = 0;
    int writers = 0, opens = 0;
    int64_t used = 0;     // when it was last asked for; higher is later
    std::vector<Chunk> chunks;
    std::set<int> dirty;
    bool told = false;    // name, size and time as they are saved
    bool saving = false;  // on its way to the browser's storage, not there yet
    int64_t safe = 0;     // the size it was last saved with
    int64_t grew = 0;     // when the chunk it is growing in was last saved
};
using Ref = std::shared_ptr<Node>;

struct Open {
    Ref node;
    std::string path;
    int64_t pos = 0;
    bool write = false, append = false;
};

std::mutex gLock;
std::condition_variable gArrived;
std::map<std::string, Ref> gNodes;
std::vector<std::unique_ptr<Open>> gOpen(3);  // 0, 1 and 2 are the console
std::vector<int> gGone, gWanted;
int gNextId = 1;
bool gFull = false;
int64_t gClock = 0;
int64_t gMost = INT64_MAX;  // about how much of the memory files may take
std::atomic<void*> gReserve{nullptr};
std::atomic<bool> gShort{false};

std::string clean(const char* p) {
    std::string out;
    std::string part;
    std::vector<std::string> parts;
    for (const char* c = p;; ++c) {
        if (*c == '/' || !*c) {
            if (part == "..") { if (!parts.empty()) parts.pop_back(); }
            else if (!part.empty() && part != ".") parts.push_back(part);
            part.clear();
            if (!*c) break;
        } else part += *c;
    }
    for (auto& x : parts) out += '/' + x;
    return out.empty() ? "/" : out;
}

std::string parent(const std::string& p) {
    const size_t at = p.rfind('/');
    return at == 0 || at == std::string::npos ? "/" : p.substr(0, at);
}

Ref find(const std::string& p) {
    if (p == "/") {
        static const Ref root = [] { auto r = std::make_shared<Node>(); r->dir = true; return r; }();
        return root;
    }
    auto it = gNodes.find(p);
    return it == gNodes.end() ? nullptr : it->second;
}

Ref make(const std::string& p, bool dir) {
    auto n = std::make_shared<Node>();
    n->id = gNextId++;
    n->dir = dir;
    n->mtime = nowMs();
    gNodes[p] = n;
    return n;
}

void drop(std::map<std::string, Ref>::iterator it) {
    if (!it->second->asset) gGone.push_back(it->second->id);
    gNodes.erase(it);
}

// Everything below a folder: the names sort right after it.
template <class F> void below(const std::string& p, F&& each) {
    const std::string head = p == "/" ? p : p + '/';
    for (auto it = gNodes.lower_bound(head); it != gNodes.end() && it->first.compare(0, head.size(), head) == 0; ++it) each(it->first, it->second);
}

int64_t held() {
    int64_t all = 0;
    for (auto& [p, n] : gNodes) for (auto& c : n->chunks) if (c) all += kChunk;
    return all;
}

// Lets the bytes of [n] go when they are safe in the browser's storage (or on
// the site) and nobody has it open. The first piece stays: the page's thread
// reads how long a take is from it, and can't wait.
int64_t letGo(Node& n, bool all = false) {
    if (n.dir || !n.here || n.size == 0 || n.opens > 0 || n.writers > 0 || (!n.asset && (!n.dirty.empty() || !n.told || n.saving))) return 0;
    int64_t gone = 0;
    for (size_t c = all ? 0 : 1; c < n.chunks.size(); ++c) if (n.chunks[c]) { n.chunks[c].reset(); gone += kChunk; }
    if (!all && gone == 0) return 0;
    n.chunks.resize(all ? 0 : std::min<size_t>(1, n.chunks.size()));
    n.here = false;
    return gone;
}

// Makes room for at least [bytes] by letting go of what was used longest ago.
int64_t makeRoom(int64_t bytes, const Node* but = nullptr) {
    std::vector<Node*> old;
    for (auto& [p, n] : gNodes) if (n.get() != but && !n->dir && n->here && n->chunks.size() > 1 && p.compare(0, 6, "/cache") != 0) old.push_back(n.get());
    std::sort(old.begin(), old.end(), [](Node* a, Node* b) { return a->used < b->used; });
    int64_t gone = 0;
    for (Node* n : old) { if (gone >= bytes) break; gone += letGo(*n); }
    return gone;
}

int64_t gCounted = 0;  // bytes in chunks, looked at anew now and then
uint8_t* piece(const Node* forWhom) {
    static int since = 0;
    if (since++ % 64 == 0) gCounted = held();
    if (gCounted + kChunk > gMost) { gCounted -= makeRoom(32 * kChunk, forWhom); }
    auto* p = static_cast<uint8_t*>(malloc(kChunk));
    if (!p && makeRoom(64 * kChunk, forWhom) > 0) p = static_cast<uint8_t*>(malloc(kChunk));
    if (!p) { gShort = true; return nullptr; }
    gCounted += kChunk;
    return p;
}

// What new does when nothing is left: old files go first, then a piece that is
// kept for this. With neither the engine ends, as it always did.
void whenOut() {
    {
        std::unique_lock<std::mutex> lock(gLock, std::try_to_lock);
        if (lock.owns_lock() && makeRoom(64 * kChunk) > 0) return;
    }
    gShort = true;
    if (void* r = gReserve.exchange(nullptr)) { free(r); return; }
    abort();
}

// True when the bytes are there. The page's thread doesn't wait.
bool bring(std::unique_lock<std::mutex>& lock, const Ref& n) {
    n->used = ++gClock;
    if (n->here) return true;
    if (n->failed) { n->failed = false; }
    if (std::find(gWanted.begin(), gWanted.end(), n->id) == gWanted.end()) gWanted.push_back(n->id);
    if (emscripten_is_main_browser_thread()) return !n->chunks.empty() && n->chunks[0];
    gArrived.wait(lock, [&] { return n->here || n->failed; });
    return n->here;
}

int64_t readAt(const Node& n, uint8_t* to, int64_t count, int64_t pos) {
    count = std::min(count, n.size - pos);
    if (!n.here) count = std::min(count, kChunk - pos);  // of one that was let go only the start is there
    int64_t done = 0;
    while (done < count) {
        const int64_t at = pos + done;
        const size_t c = static_cast<size_t>(at / kChunk);
        const int64_t in = at % kChunk, k = std::min(kChunk - in, count - done);
        if (c < n.chunks.size() && n.chunks[c]) memcpy(to + done, n.chunks[c].get() + in, static_cast<size_t>(k));
        else memset(to + done, 0, static_cast<size_t>(k));
        done += k;
    }
    return std::max<int64_t>(0, done);
}

int64_t writeAt(Node& n, const uint8_t* from, int64_t count, int64_t pos) {
    if (gFull) return -ENOSPC;
    int64_t done = 0;
    while (done < count) {
        const int64_t at = pos + done;
        const size_t c = static_cast<size_t>(at / kChunk);
        const int64_t in = at % kChunk, k = std::min(kChunk - in, count - done);
        if (n.chunks.size() <= c) n.chunks.resize(c + 1);
        if (!n.chunks[c]) {
            n.chunks[c].reset(piece(&n));
            if (!n.chunks[c]) return done ? done : -ENOSPC;
            memset(n.chunks[c].get(), 0, kChunk);
        }
        memcpy(n.chunks[c].get() + in, from + done, static_cast<size_t>(k));
        n.dirty.insert(static_cast<int>(c));
        done += k;
        n.size = std::max(n.size, at + k);
    }
    n.mtime = nowMs();
    n.told = false;
    return done;
}

void cut(Node& n, int64_t size) {
    if (size == 0) { n.chunks.clear(); n.dirty.clear(); }
    n.size = size;
    n.mtime = nowMs();
    n.told = false;
}

long rename(const std::string& from, const std::string& to) {
    Ref n = find(from);
    if (!n || from == "/") return -ENOENT;
    if (n->asset) return -EPERM;
    Ref over = find(to);
    const Ref home = find(parent(to));
    if (!home || !home->dir) return -ENOENT;
    if (from == to) return 0;
    if (over) {
        if (over->dir != n->dir) return n->dir ? -ENOTDIR : -EISDIR;
        if (over->dir) { bool any = false; below(to, [&](auto&, auto&) { any = true; }); if (any) return -ENOTEMPTY; }
        drop(gNodes.find(to));
    }
    std::vector<std::pair<std::string, Ref>> moved{{from, n}};
    if (n->dir) below(from, [&](const std::string& p, const Ref& r) { moved.push_back({p, r}); });
    for (auto& [p, r] : moved) gNodes.erase(p);
    for (auto& [p, r] : moved) { r->told = false; gNodes[to + p.substr(from.size())] = r; }
    return 0;
}

long removeOne(const std::string& p, bool dir) {
    auto it = gNodes.find(p);
    if (it == gNodes.end()) return -ENOENT;
    if (it->second->asset) return -EPERM;
    if (it->second->dir != dir) return dir ? -ENOTDIR : -EISDIR;
    if (dir) { bool any = false; below(p, [&](auto&, auto&) { any = true; }); if (any) return -ENOTEMPTY; }
    drop(it);
    return 0;
}

long statOf(const Node& n, struct stat* s) {
    memset(s, 0, sizeof *s);
    s->st_mode = n.dir ? S_IFDIR | 0777 : S_IFREG | 0666;
    s->st_ino = static_cast<ino_t>(n.id);
    s->st_nlink = 1;
    s->st_size = n.size;
    s->st_blksize = 4096;
    s->st_blocks = (n.size + 511) / 512;
    s->st_mtim.tv_sec = s->st_ctim.tv_sec = s->st_atim.tv_sec = n.mtime / 1000;
    s->st_mtim.tv_nsec = (n.mtime % 1000) * 1000000;
    return 0;
}

Open* opened(int fd) { return fd >= 3 && fd < static_cast<int>(gOpen.size()) ? gOpen[fd].get() : nullptr; }

using Lock = std::unique_lock<std::mutex>;

}  // namespace

extern "C" {

// ---- what libc asks for ----

__wasi_fd_t __syscall_open(long path, long flags, ...) {
    Lock lock(gLock);
    const std::string p = clean(reinterpret_cast<const char*>(path));
    const int mode = flags & O_ACCMODE;
    const bool write = mode == O_WRONLY || mode == O_RDWR;
    Ref n = find(p);
    if (!n) {
        if (!(flags & O_CREAT)) return -ENOENT;
        const Ref home = find(parent(p));
        if (!home || !home->dir) return -ENOENT;
        n = make(p, false);
    } else {
        if ((flags & O_EXCL) && (flags & O_CREAT)) return -EEXIST;
        if ((flags & O_DIRECTORY) && !n->dir) return -ENOTDIR;
        if (write && (n->dir || n->asset)) return n->dir ? -EISDIR : -EROFS;
        if (write && (flags & O_TRUNC)) { n->here = true; cut(*n, 0); }
        else if (!n->dir && !bring(lock, n)) return -EIO;
    }
    auto o = std::make_unique<Open>();
    o->node = n;
    o->path = p;
    o->write = write;
    o->append = flags & O_APPEND;
    if (write) ++n->writers;
    ++n->opens;
    for (size_t i = 3; i < gOpen.size(); ++i) if (!gOpen[i]) { gOpen[i] = std::move(o); return static_cast<__wasi_fd_t>(i); }
    gOpen.push_back(std::move(o));
    return static_cast<__wasi_fd_t>(gOpen.size() - 1);
}

__wasi_errno_t __wasi_fd_close(__wasi_fd_t fd) {
    Lock lock(gLock);
    Open* o = opened(fd);
    if (!o) return fd < 3 ? __WASI_ERRNO_SUCCESS : __WASI_ERRNO_BADF;
    if (o->write) --o->node->writers;
    --o->node->opens;
    gOpen[fd].reset();
    return __WASI_ERRNO_SUCCESS;
}

__wasi_errno_t __wasi_fd_read(__wasi_fd_t fd, const __wasi_iovec_t* iovs, size_t count, __wasi_size_t* got) {
    Lock lock(gLock);
    Open* o = opened(fd);
    if (!o) return __WASI_ERRNO_BADF;
    if (o->node->dir) return __WASI_ERRNO_ISDIR;
    // Opened from the page's thread while its bytes were away: a thread of the engine waits for them here.
    if (!o->node->here) { const Ref n = o->node; if (!bring(lock, n) || !(o = opened(fd))) return __WASI_ERRNO_IO; }
    int64_t all = 0;
    for (size_t i = 0; i < count; ++i) {
        const int64_t k = readAt(*o->node, iovs[i].buf, static_cast<int64_t>(iovs[i].buf_len), o->pos);
        o->pos += k;
        all += k;
        if (k < static_cast<int64_t>(iovs[i].buf_len)) break;
    }
    *got = static_cast<__wasi_size_t>(all);
    return __WASI_ERRNO_SUCCESS;
}

EM_JS(void, web_print, (const char* text, int length), { console.log(UTF8ToString(text, length)); });

__wasi_errno_t __wasi_fd_write(__wasi_fd_t fd, const __wasi_ciovec_t* iovs, size_t count, __wasi_size_t* put) {
    if (fd < 3) {
        static std::mutex printing;
        static std::string line;
        std::lock_guard<std::mutex> l(printing);
        size_t all = 0;
        for (size_t i = 0; i < count; ++i) { line.append(reinterpret_cast<const char*>(iovs[i].buf), iovs[i].buf_len); all += iovs[i].buf_len; }
        for (size_t at; (at = line.find('\n')) != std::string::npos; line.erase(0, at + 1)) web_print(line.c_str(), static_cast<int>(at));
        *put = static_cast<__wasi_size_t>(all);
        return __WASI_ERRNO_SUCCESS;
    }
    Lock lock(gLock);
    Open* o = opened(fd);
    if (!o || !o->write) return __WASI_ERRNO_BADF;
    int64_t all = 0;
    for (size_t i = 0; i < count; ++i) {
        if (iovs[i].buf_len == 0) continue;
        if (o->append) o->pos = o->node->size;
        const int64_t k = writeAt(*o->node, iovs[i].buf, static_cast<int64_t>(iovs[i].buf_len), o->pos);
        if (k < 0) { if (all) break; return __WASI_ERRNO_NOSPC; }
        o->pos += k;
        all += k;
    }
    *put = static_cast<__wasi_size_t>(all);
    return __WASI_ERRNO_SUCCESS;
}

__wasi_errno_t __wasi_fd_pread(__wasi_fd_t fd, const __wasi_iovec_t* iovs, size_t count, __wasi_filesize_t at, __wasi_size_t* got) {
    Lock lock(gLock);
    Open* o = opened(fd);
    if (!o) return __WASI_ERRNO_BADF;
    if (!o->node->here) { const Ref n = o->node; if (!bring(lock, n) || !(o = opened(fd))) return __WASI_ERRNO_IO; }
    int64_t all = 0;
    for (size_t i = 0; i < count; ++i) all += readAt(*o->node, iovs[i].buf, static_cast<int64_t>(iovs[i].buf_len), static_cast<int64_t>(at) + all);
    *got = static_cast<__wasi_size_t>(all);
    return __WASI_ERRNO_SUCCESS;
}

__wasi_errno_t __wasi_fd_seek(__wasi_fd_t fd, __wasi_filedelta_t offset, __wasi_whence_t whence, __wasi_filesize_t* now) {
    if (fd < 3) return __WASI_ERRNO_SPIPE;
    Lock lock(gLock);
    Open* o = opened(fd);
    if (!o) return __WASI_ERRNO_BADF;
    const int64_t to = offset + (whence == SEEK_SET ? 0 : whence == SEEK_CUR ? o->pos : o->node->size);
    if (to < 0) return __WASI_ERRNO_INVAL;
    o->pos = to;
    if (now) *now = static_cast<__wasi_filesize_t>(to);
    return __WASI_ERRNO_SUCCESS;
}

__wasi_errno_t __wasi_fd_sync(__wasi_fd_t) { return __WASI_ERRNO_SUCCESS; }

__wasi_errno_t __wasi_fd_fdstat_get(__wasi_fd_t fd, __wasi_fdstat_t* s) {
    memset(s, 0, sizeof *s);
    s->fs_filetype = fd < 3 ? __WASI_FILETYPE_CHARACTER_DEVICE : __WASI_FILETYPE_REGULAR_FILE;
    return __WASI_ERRNO_SUCCESS;
}

long __syscall_stat64(long path, long buf) {
    Lock lock(gLock);
    const Ref n = find(clean(reinterpret_cast<const char*>(path)));
    return n ? statOf(*n, reinterpret_cast<struct stat*>(buf)) : -ENOENT;
}
long __syscall_lstat64(long path, long buf) { return __syscall_stat64(path, buf); }
long __syscall_fstatat64(long, long path, long buf, long) { return __syscall_stat64(path, buf); }
long __syscall_newfstatat(long, long path, long buf, long) { return __syscall_stat64(path, buf); }
long __syscall_fstat64(long fd, long buf) {
    Lock lock(gLock);
    Open* o = opened(static_cast<int>(fd));
    return o ? statOf(*o->node, reinterpret_cast<struct stat*>(buf)) : -EBADF;
}
long __syscall_mkdir(long path, long) {
    Lock lock(gLock);
    const std::string p = clean(reinterpret_cast<const char*>(path));
    if (find(p)) return -EEXIST;
    const Ref home = find(parent(p));
    if (!home || !home->dir) return -ENOENT;
    make(p, true);
    return 0;
}
long __syscall_unlink(long path) { Lock lock(gLock); return removeOne(clean(reinterpret_cast<const char*>(path)), false); }
long __syscall_rmdir(long path) { Lock lock(gLock); return removeOne(clean(reinterpret_cast<const char*>(path)), true); }
long __syscall_unlinkat(long, long path, long flags) { return flags ? __syscall_rmdir(path) : __syscall_unlink(path); }
long __syscall_rename(long from, long to) {
    Lock lock(gLock);
    return rename(clean(reinterpret_cast<const char*>(from)), clean(reinterpret_cast<const char*>(to)));
}
long __syscall_access(long path, long) { Lock lock(gLock); return find(clean(reinterpret_cast<const char*>(path))) ? 0 : -ENOENT; }
long __syscall_faccessat(long, long path, long amode, long) { return __syscall_access(path, amode); }
long __syscall_fcntl64(long, long, ...) { return 0; }
long __syscall_ioctl(long, long, ...) { return -ENOTTY; }
long __syscall_getcwd(long buf, long size) { if (size < 2) return -ERANGE; strcpy(reinterpret_cast<char*>(buf), "/"); return 2; }
long __syscall_getdents64(long fd, long dirp, long count) {
    Lock lock(gLock);
    Open* o = opened(static_cast<int>(fd));
    if (!o) return -EBADF;
    if (!o->node->dir) return -ENOTDIR;
    std::vector<std::pair<std::string, bool>> all;
    const size_t cutAt = o->path == "/" ? 1 : o->path.size() + 1;
    below(o->path, [&](const std::string& p, const Ref& r) { if (p.find('/', cutAt) == std::string::npos) all.push_back({p.substr(cutAt), r->dir}); });
    auto* out = reinterpret_cast<dirent*>(dirp);
    long bytes = 0;
    for (; o->pos < static_cast<int64_t>(all.size()) && bytes + static_cast<long>(sizeof(dirent)) <= count; ++o->pos, ++out, bytes += sizeof(dirent)) {
        const auto& [name, dir] = all[static_cast<size_t>(o->pos)];
        out->d_ino = 1;
        out->d_off = o->pos + 1;
        out->d_reclen = sizeof(dirent);
        out->d_type = dir ? DT_DIR : DT_REG;
        strncpy(out->d_name, name.c_str(), sizeof out->d_name - 1);
        out->d_name[sizeof out->d_name - 1] = 0;
    }
    return bytes;
}

// ---- what the page asks for, always from its own thread ----

#define PAGE EMSCRIPTEN_KEEPALIVE

// A file or folder there was before: its bytes come when they are asked for.
PAGE void files_know(const char* path, int id, int dir, double size, double mtime, int asset) {
    Lock lock(gLock);
    auto n = std::make_shared<Node>();
    n->id = id;
    n->dir = dir;
    n->size = static_cast<int64_t>(size);
    n->mtime = static_cast<int64_t>(mtime);
    n->here = dir || size == 0;
    n->asset = asset;
    n->told = true;
    gNodes[path] = n;
    if (!asset) gNextId = std::max(gNextId, id + 1);
}

// The next file a thread waits for, or 0.
PAGE int files_wanted() {
    Lock lock(gLock);
    if (gWanted.empty()) return 0;
    const int id = gWanted.front();
    gWanted.erase(gWanted.begin());
    return id;
}

static Ref byId(int id) { for (auto& [p, n] : gNodes) if (n->id == id) return n; return nullptr; }

// Where chunk [c] of a file goes; the page writes it there, then says so.
PAGE uint8_t* files_room(int id, int c) {
    Lock lock(gLock);
    const Ref n = byId(id);
    if (!n) return nullptr;
    if (n->here) return reinterpret_cast<uint8_t*>(-1);  // it came some other way meanwhile
    if (static_cast<int>(n->chunks.size()) <= c) n->chunks.resize(c + 1);
    // The start may have stayed, and somebody may be reading it.
    if (n->chunks[c]) return n->chunks[c].get();
    n->chunks[c].reset(piece(n.get()));
    if (n->chunks[c]) memset(n->chunks[c].get(), 0, kChunk);
    return n->chunks[c].get();
}
PAGE void files_arrived(int id, int ok) {
    Lock lock(gLock);
    if (const Ref n = byId(id)) { n->here = n->here || ok; n->failed = !n->here; if (n->failed) n->chunks.clear(); }
    gArrived.notify_all();
}

// 0: not there, 1: a file, 2: a folder, 3: a file that isn't in memory yet.
PAGE int files_kind(const char* path) { Lock lock(gLock); const Ref n = find(clean(path)); return !n ? 0 : n->dir ? 2 : n->here ? 1 : 3; }
PAGE int files_id(const char* path) { Lock lock(gLock); const Ref n = find(clean(path)); return n ? n->id : 0; }
PAGE double files_size(const char* path) { Lock lock(gLock); const Ref n = find(clean(path)); return n && !n->dir ? static_cast<double>(n->size) : 0; }
PAGE double files_time(const char* path) { Lock lock(gLock); const Ref n = find(clean(path)); return n ? static_cast<double>(n->mtime) : 0; }
PAGE int files_set_time(const char* path, double ms) {
    Lock lock(gLock);
    const Ref n = find(clean(path));
    if (!n || n->asset) return 0;
    n->mtime = static_cast<int64_t>(ms);
    n->told = false;
    return 1;
}
PAGE int files_mkdir(const char* path) { return __syscall_mkdir(reinterpret_cast<long>(path), 0) == 0; }
PAGE int files_remove(const char* path) {
    Lock lock(gLock);
    const std::string p = clean(path);
    const Ref n = find(p);
    return n && removeOne(p, n->dir) == 0;
}
PAGE int files_rename(const char* from, const char* to) { Lock lock(gLock); return rename(clean(from), clean(to)) == 0; }

static std::string gText;
// The names in a folder, a line each.
PAGE const char* files_list(const char* path) {
    Lock lock(gLock);
    gText.clear();
    const std::string p = clean(path);
    const size_t cutAt = p == "/" ? 1 : p.size() + 1;
    below(p, [&](const std::string& q, const Ref&) { if (q.find('/', cutAt) == std::string::npos) gText += q.substr(cutAt) + '\n'; });
    return gText.c_str();
}

// Bytes at a place. Reading: how many there were, -1 when it isn't in memory.
PAGE int files_read(const char* path, double pos, uint8_t* to, int count) {
    Lock lock(gLock);
    const Ref n = find(clean(path));
    if (!n || n->dir) return -1;
    if (!n->here && (n->chunks.empty() || !n->chunks[0] || pos + count > kChunk)) return -1;
    n->used = ++gClock;
    return static_cast<int>(readAt(*n, to, count, static_cast<int64_t>(pos)));
}
PAGE int files_write(const char* path, double pos, const uint8_t* from, int count) {
    Lock lock(gLock);
    const Ref n = find(clean(path));
    if (!n || n->dir || n->asset || !n->here) return -1;
    return static_cast<int>(writeAt(*n, from, count, static_cast<int64_t>(pos)));
}
// An empty file, whatever was there. False when there is no folder for it.
PAGE int files_empty(const char* path) {
    Lock lock(gLock);
    const std::string p = clean(path);
    Ref n = find(p);
    if (n) { if (n->dir || n->asset || gFull) return 0; n->here = true; cut(*n, 0); return 1; }
    const Ref home = find(parent(p));
    if (!home || !home->dir || gFull) return 0;
    make(p, false);
    return 1;
}

PAGE void files_full(int full) { Lock lock(gLock); gFull = full; }

// What has changed since the last time, for the page to save, as lines:
// "-<id>" for one that is gone, else "<id> <dir> <size> <time> <chunks,...> <path>".
// Everything named counts as saved from here on; files_again takes it back.
PAGE const char* files_changes() {
    Lock lock(gLock);
    gText.clear();
    for (int id : gGone) gText += '-' + std::to_string(id) + '\n';
    gGone.clear();
    for (auto& [p, n] : gNodes) {
        if (n->asset || (n->told && n->dirty.empty()) || p.compare(0, 6, "/cache") == 0) continue;  // what is only passing through
        std::string list;
        const int last = static_cast<int>((n->size - 1) / kChunk);
        bool growing = false;
        for (auto it = n->dirty.begin(); it != n->dirty.end();) {
            // The chunk a take is growing in is saved once a second: that is
            // the most a page can lose that goes down under one.
            if (n->writers > 0 && *it == last && n->size % kChunk != 0) {
                if (nowMs() - n->grew < 1000) { growing = true; ++it; continue; }
                n->grew = nowMs();
            }
            list += (list.empty() ? "" : ",") + std::to_string(*it);
            it = n->dirty.erase(it);
        }
        if (n->told && list.empty()) continue;
        n->told = n->writers == 0;
        n->saving = true;
        // Never longer than what is there: a page that went down in between
        // would find silence at the end that nobody recorded.
        n->safe = growing ? std::min(n->size, std::max(n->safe, last * kChunk)) : n->size;
        gText += std::to_string(n->id) + ' ' + (n->dir ? '1' : '0') + ' ' + std::to_string(n->safe) + ' ' + std::to_string(n->mtime) + ' ' + (list.empty() ? "-" : list) + ' ' + p + '\n';
    }
    return gText.c_str();
}
PAGE const uint8_t* files_chunk(int id, int c) {
    Lock lock(gLock);
    const Ref n = byId(id);
    return n && c < static_cast<int>(n->chunks.size()) ? n->chunks[c].get() : nullptr;
}
PAGE void files_again(int id, int c) {
    Lock lock(gLock);
    if (const Ref n = byId(id)) { n->told = false; if (c >= 0) n->dirty.insert(c); }
}

// Lets go of the bytes below a folder that are saved and not open: they are
// brought in again when they are asked for.
PAGE void files_let_go(const char* path) {
    Lock lock(gLock);
    below(clean(path), [&](const std::string&, const Ref& n) { letGo(*n, true); });
}
// The page's last save is over; what of it failed was taken back before (files_again).
PAGE void files_saved() { Lock lock(gLock); for (auto& [p, n] : gNodes) n->saving = false; }

// About how many bytes files may take before old ones are let go, and the piece that is kept for hard times.
PAGE void files_most(double bytes) {
    { Lock lock(gLock); gMost = static_cast<int64_t>(bytes); }
    if (!gReserve) gReserve = malloc(kReserve);
    std::set_new_handler(whenOut);
}
PAGE double files_held() { Lock lock(gLock); return static_cast<double>(held()); }
// True once after memory ran out; the piece is taken back as soon as there is room for it.
PAGE int files_short() {
    if (!gReserve) gReserve = malloc(kReserve);
    return gShort.exchange(false);
}
PAGE int files_chunk_size() { return static_cast<int>(kChunk); }

}  // extern "C"
