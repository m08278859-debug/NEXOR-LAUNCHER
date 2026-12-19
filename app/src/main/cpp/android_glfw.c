// libglfw.so для Android: подмножество GLFW 3.3 API поверх EGL.
// LWJGL загружает эту библиотеку вместо настоящей GLFW.
#include <android/log.h>
#include <android/native_window.h>
#include <EGL/egl.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <sys/resource.h>
#include <sys/syscall.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <fcntl.h>
#include <errno.h>
#include <stddef.h>

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "NEXOR-GLFW", __VA_ARGS__)
// диагностика прямо в game.log (LOG пишет только в logcat)
#define ELOG(...) do { fprintf(stderr, "[NEXOR] " __VA_ARGS__); fputc('\n', stderr); fflush(stderr); } while (0)
#define EXPORT __attribute__((visibility("default")))
// EGL через указатели: с ANGLE MobileGlues сам экспортирует eglXxx и пересылает их в ANGLE, окно и контекст надо делать через них
static __typeof__(&eglGetDisplay) pf_eglGetDisplay = &eglGetDisplay;
static __typeof__(&eglInitialize) pf_eglInitialize = &eglInitialize;
static __typeof__(&eglChooseConfig) pf_eglChooseConfig = &eglChooseConfig;
static __typeof__(&eglCreateWindowSurface) pf_eglCreateWindowSurface = &eglCreateWindowSurface;
static __typeof__(&eglCreateContext) pf_eglCreateContext = &eglCreateContext;
static __typeof__(&eglGetError) pf_eglGetError = &eglGetError;
static __typeof__(&eglMakeCurrent) pf_eglMakeCurrent = &eglMakeCurrent;
static __typeof__(&eglDestroySurface) pf_eglDestroySurface = &eglDestroySurface;
static __typeof__(&eglDestroyContext) pf_eglDestroyContext = &eglDestroyContext;
static __typeof__(&eglGetProcAddress) pf_eglGetProcAddress = &eglGetProcAddress;
static __typeof__(&eglGetCurrentContext) pf_eglGetCurrentContext = &eglGetCurrentContext;
static __typeof__(&eglSwapInterval) pf_eglSwapInterval = &eglSwapInterval;
static __typeof__(&eglSwapBuffers) pf_eglSwapBuffers = &eglSwapBuffers;
static __typeof__(&eglCreatePbufferSurface) pf_eglCreatePbufferSurface = NULL;
#define eglGetDisplay pf_eglGetDisplay
#define eglInitialize pf_eglInitialize
#define eglChooseConfig pf_eglChooseConfig
#define eglCreateWindowSurface pf_eglCreateWindowSurface
#define eglCreateContext pf_eglCreateContext
#define eglGetError pf_eglGetError
#define eglMakeCurrent pf_eglMakeCurrent
#define eglDestroySurface pf_eglDestroySurface
#define eglDestroyContext pf_eglDestroyContext
#define eglGetProcAddress pf_eglGetProcAddress
#define eglGetCurrentContext pf_eglGetCurrentContext
#define eglSwapInterval pf_eglSwapInterval
#define eglSwapBuffers pf_eglSwapBuffers
static void egl_use_mg(void* lib) {
    int n = 0;
    { void* q = dlsym(lib, "eglGetDisplay"); if (q) { pf_eglGetDisplay = q; n++; } }
    { void* q = dlsym(lib, "eglInitialize"); if (q) { pf_eglInitialize = q; n++; } }
    { void* q = dlsym(lib, "eglChooseConfig"); if (q) { pf_eglChooseConfig = q; n++; } }
    { void* q = dlsym(lib, "eglCreateWindowSurface"); if (q) { pf_eglCreateWindowSurface = q; n++; } }
    { void* q = dlsym(lib, "eglCreateContext"); if (q) { pf_eglCreateContext = q; n++; } }
    { void* q = dlsym(lib, "eglGetError"); if (q) { pf_eglGetError = q; n++; } }
    { void* q = dlsym(lib, "eglMakeCurrent"); if (q) { pf_eglMakeCurrent = q; n++; } }
    { void* q = dlsym(lib, "eglDestroySurface"); if (q) { pf_eglDestroySurface = q; n++; } }
    { void* q = dlsym(lib, "eglDestroyContext"); if (q) { pf_eglDestroyContext = q; n++; } }
    { void* q = dlsym(lib, "eglGetProcAddress"); if (q) { pf_eglGetProcAddress = q; n++; } }
    { void* q = dlsym(lib, "eglGetCurrentContext"); if (q) { pf_eglGetCurrentContext = q; n++; } }
    { void* q = dlsym(lib, "eglSwapInterval"); if (q) { pf_eglSwapInterval = q; n++; } }
    { void* q = dlsym(lib, "eglSwapBuffers"); if (q) { pf_eglSwapBuffers = q; n++; } }
    { void* q = dlsym(lib, "eglCreatePbufferSurface"); if (q) { pf_eglCreatePbufferSurface = q; n++; } }
    fprintf(stderr, "[NEXOR] ANGLE: EGL через MobileGlues, функций %d из 14\n", n); fflush(stderr);
}

typedef struct { int width, height, redBits, greenBits, blueBits, refreshRate; } VidMode;
typedef void (*errfun)(int, const char*);
typedef void (*keyfun)(void*, int, int, int, int);
typedef void (*charfun)(void*, unsigned int);
typedef void (*charmodsfun)(void*, unsigned int, int);
typedef void (*mbfun)(void*, int, int, int);
typedef void (*cposfun)(void*, double, double);
typedef void (*centerfun)(void*, int);
typedef void (*scrollfun)(void*, double, double);
typedef void (*dropfun)(void*, int, const char**);
typedef void (*sizefun)(void*, int, int);
typedef void (*focusfun)(void*, int);
typedef void (*closefun)(void*);
typedef void (*scalefun)(void*, float, float);

static struct {
    ANativeWindow* volatile win; int w, h, size_dirty; volatile int surf_dirty;
    EGLDisplay dpy; EGLSurface surf; EGLContext ctx; EGLConfig cfg;
    void* gl_lib;
    errfun err; keyfun key; charfun chr; charmodsfun chrmods; mbfun mbtn; cposfun cpos;
    centerfun center; scrollfun scroll; dropfun drop; sizefun size; sizefun fbsize; sizefun pos;
    focusfun focus; closefun close; centerfun iconify; closefun refresh; centerfun maximize; scalefun scale;
    double cx, cy; int cursor_mode; char keys[512]; char mouse[16];
    int should_close, created, offscreen; void* user; char* clip; struct timespec t0; double toff;
    VidMode vm; int mon; void* monlist[1];
} G = { .cursor_mode = 0x34001 };

// ---------- очередь событий из Android ----------
typedef struct { int type; double a, b; int c; } Ev;
#define QN 2048
static Ev q[QN]; static int qh = 0, qt = 0;
static pthread_mutex_t qm = PTHREAD_MUTEX_INITIALIZER;

EXPORT void smc_push_event(int type, double a, double b, int c) {
    pthread_mutex_lock(&qm);
    q[qt].type = type; q[qt].a = a; q[qt].b = b; q[qt].c = c;
    qt = (qt + 1) % QN;
    if (qt == qh) qh = (qh + 1) % QN;
    pthread_mutex_unlock(&qm);
}

EXPORT void smc_surface_lost(void) { G.win = NULL; }

EXPORT void smc_set_surface(ANativeWindow* w, int width, int height) {
    if (G.created && w && w != G.win) G.surf_dirty = 1;
    G.win = w;
    if (G.w != width || G.h != height) G.size_dirty = 1;
    G.w = width; G.h = height;
}

#define OS_ON 0



EXPORT int smc_set_gl_lib(const char* path) {
    if (path == NULL || *path == '\0') return 0;
    if (G.gl_lib != NULL) {
        return 1;
    }
    G.gl_lib = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    LOG("GL provider %s -> %p", path, G.gl_lib);
    if (!G.gl_lib) {
        const char* error = dlerror();
        ELOG("не удалось загрузить GL-библиотеку %s: %s", path,
             error ? error : "unknown dlopen error");
        return 0;
    }
    // Resolve EGL from the selected GL implementation (for example MobileGlues).
    egl_use_mg(G.gl_lib);
    return 1;
}


// ---------- отдельный HotSpot: IPC и разделяемый framebuffer ----------
#define NEXOR_FRAME_MAGIC 0x4e584652u
#define NEXOR_FRAME_HEADER 64
#define NEXOR_FRAME_SLOTS 3
static int nexor_ipc_fd = -1;
static char nexor_ipc_rx[8192];
static size_t nexor_ipc_rx_used = 0;
static int nexor_frame_fd = -1;
static void* nexor_frame_map = MAP_FAILED;
static size_t nexor_frame_size = 0;
static uint32_t nexor_frame_max_width = 0;
static uint32_t nexor_frame_max_height = 0;

static int nexor_connect_host(void) {
    const char* name = getenv("NEXOR_BRIDGE_SOCKET");
    if (!name || !*name) return 0;
    size_t length = strlen(name);
    if (length > sizeof(((struct sockaddr_un*)0)->sun_path) - 2) return 0;
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) return 0;
    struct sockaddr_un address;
    memset(&address, 0, sizeof(address));
    address.sun_family = AF_UNIX;
    address.sun_path[0] = '\0';
    memcpy(address.sun_path + 1, name, length);
    socklen_t address_length = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + 1 + length);
    if (connect(fd, (struct sockaddr*)&address, address_length) != 0) {
        ELOG("IPC connect failed: %s", strerror(errno));
        close(fd);
        return 0;
    }
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    nexor_ipc_fd = fd;
    const char hello[] = "GLFW_CONNECTED\n";
    (void)send(fd, hello, sizeof(hello) - 1, MSG_NOSIGNAL);
    return 1;
}

static int nexor_map_framebuffer(void) {
    const char* path = getenv("NEXOR_FRAMEBUFFER_PATH");
    if (!path || !*path) return 0;
    nexor_frame_fd = open(path, O_RDWR | O_CLOEXEC);
    if (nexor_frame_fd < 0) {
        ELOG("framebuffer open failed: %s", strerror(errno));
        return 0;
    }
    struct stat info;
    if (fstat(nexor_frame_fd, &info) != 0 || info.st_size < NEXOR_FRAME_HEADER) return 0;
    nexor_frame_size = (size_t)info.st_size;
    nexor_frame_map = mmap(NULL, nexor_frame_size, PROT_READ | PROT_WRITE, MAP_SHARED, nexor_frame_fd, 0);
    if (nexor_frame_map == MAP_FAILED) return 0;
    uint32_t* header = (uint32_t*)nexor_frame_map;
    if (header[0] != NEXOR_FRAME_MAGIC || header[9] != NEXOR_FRAME_SLOTS) return 0;
    nexor_frame_max_width = header[7];
    nexor_frame_max_height = header[8];
    if (nexor_frame_max_width == 0 || nexor_frame_max_height == 0) return 0;
    size_t required = NEXOR_FRAME_HEADER +
        (size_t)nexor_frame_max_width * nexor_frame_max_height * 4 * NEXOR_FRAME_SLOTS;
    if (required > nexor_frame_size) return 0;
    return 1;
}

static void nexor_handle_input_line(char* line) {
    int a = 0, b = 0;
    double x = 0.0, y = 0.0;
    if (sscanf(line, "KEY|%d|%d", &a, &b) == 2) smc_push_event(1, a, 0.0, b);
    else if (sscanf(line, "CHAR|%d", &a) == 1) smc_push_event(2, a, 0.0, 0);
    else if (strncmp(line, "MOVE|", 5) == 0) {
        double dx = 0.0, dy = 0.0, absolute_x = 0.0, absolute_y = 0.0;
        if (sscanf(line, "MOVE|%lf|%lf|%lf|%lf", &dx, &dy, &absolute_x, &absolute_y) == 4) {
            if (G.cursor_mode == 0x34003) smc_push_event(7, dx, dy, 0);
            else smc_push_event(3, absolute_x, absolute_y, 0);
        }
    }
    else if (sscanf(line, "MOUSE|%d|%d|%lf|%lf", &a, &b, &x, &y) == 4) {
        smc_push_event(3, x, y, 0);
        smc_push_event(4, a, 0.0, b);
    }
    else if (sscanf(line, "SCROLL|%lf|%lf", &x, &y) == 2) smc_push_event(5, x, y, 0);
    else if (sscanf(line, "FOCUS|%d", &a) == 1) smc_push_event(6, 0.0, 0.0, a);
    else if (strcmp(line, "EXIT") == 0) G.should_close = 1;
}

static void nexor_poll_host_input(void) {
    if (nexor_ipc_fd < 0) return;
    char incoming[2048];
    for (;;) {
        ssize_t count = recv(nexor_ipc_fd, incoming, sizeof(incoming), MSG_DONTWAIT);
        if (count < 0) {
            if (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) break;
            G.should_close = 1;
            break;
        }
        if (count == 0) { G.should_close = 1; break; }
        for (ssize_t i = 0; i < count; ++i) {
            char ch = incoming[i];
            if (ch == '\n') {
                nexor_ipc_rx[nexor_ipc_rx_used] = '\0';
                if (nexor_ipc_rx_used > 0) nexor_handle_input_line(nexor_ipc_rx);
                nexor_ipc_rx_used = 0;
            } else if (ch != '\\r' && nexor_ipc_rx_used + 1 < sizeof(nexor_ipc_rx)) {
                nexor_ipc_rx[nexor_ipc_rx_used++] = ch;
            } else {
                nexor_ipc_rx_used = 0;
            }
        }
    }
}

static int nexor_publish_frame(void) {
    if (nexor_frame_map == MAP_FAILED || G.w <= 0 || G.h <= 0 ||
        (uint32_t)G.w > nexor_frame_max_width || (uint32_t)G.h > nexor_frame_max_height) return 0;
    typedef void (*read_pixels_fn)(int, int, int, int, unsigned int, unsigned int, void*);
    typedef void (*finish_fn)(void);
    read_pixels_fn read_pixels = (read_pixels_fn)(G.gl_lib ? dlsym(G.gl_lib, "glReadPixels") : NULL);
    if (!read_pixels) read_pixels = (read_pixels_fn)eglGetProcAddress("glReadPixels");
    finish_fn finish = (finish_fn)(G.gl_lib ? dlsym(G.gl_lib, "glFinish") : NULL);
    if (!finish) finish = (finish_fn)eglGetProcAddress("glFinish");
    if (!read_pixels) {
        ELOG("MobileGlues does not expose glReadPixels; frame transport unavailable");
        G.should_close = 1;
        return 0;
    }
    if (finish) finish();

    uint8_t* map = (uint8_t*)nexor_frame_map;
    volatile uint32_t* active_ptr = (volatile uint32_t*)(map + 24);
    volatile uint64_t* sequence_ptr = (volatile uint64_t*)(map + 16);
    uint32_t active = __atomic_load_n(active_ptr, __ATOMIC_ACQUIRE);
    uint32_t next_slot = (active + 1) % NEXOR_FRAME_SLOTS;
    size_t slot_bytes = (size_t)nexor_frame_max_width * nexor_frame_max_height * 4;
    uint8_t* destination = map + NEXOR_FRAME_HEADER + next_slot * slot_bytes;
    read_pixels(0, 0, G.w, G.h, 0x1908 /* GL_RGBA */, 0x1401 /* GL_UNSIGNED_BYTE */, destination);
    __atomic_store_n((volatile uint32_t*)(map + 4), (uint32_t)G.w, __ATOMIC_RELEASE);
    __atomic_store_n((volatile uint32_t*)(map + 8), (uint32_t)G.h, __ATOMIC_RELEASE);
    __atomic_store_n(active_ptr, next_slot, __ATOMIC_RELEASE);
    __atomic_add_fetch(sequence_ptr, 1ULL, __ATOMIC_RELEASE);
    return 1;
}
\nstatic double now(void) {
    struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t);
    return (t.tv_sec - G.t0.tv_sec) + (t.tv_nsec - G.t0.tv_nsec) / 1e9;
}

// ---------- инициализация ----------
EXPORT int glfwInit(void) {
    clock_gettime(CLOCK_MONOTONIC, &G.t0);
    G.vm.width = G.w ? G.w : 1920; G.vm.height = G.h ? G.h : 1080;
    G.vm.redBits = G.vm.greenBits = G.vm.blueBits = 8; G.vm.refreshRate = 60;
    G.monlist[0] = &G.mon;
    const char* frame_path = getenv("NEXOR_FRAMEBUFFER_PATH");
    if (frame_path && *frame_path) {
        const char* provider = getenv("NEXOR_MOBILEGLUES_PATH");
        if (!provider || smc_set_gl_lib(provider) != 1) {
            ELOG("MobileGlues could not be loaded in the external game process");
            return 0;
        }
        if (!nexor_map_framebuffer() || !nexor_connect_host()) {
            ELOG("Could not initialise shared framebuffer / local IPC");
            return 0;
        }
        G.offscreen = 1;
        ELOG("External HotSpot IPC and shared framebuffer connected");
    }
    LOG("glfwInit"); ELOG("glfwInit вызван");
    return 1;
}
EXPORT void glfwTerminate(void) { LOG("glfwTerminate"); }
EXPORT void glfwInitHint(int h, int v) {}
EXPORT void glfwGetVersion(int* a, int* b, int* c) { if (a) *a = 3; if (b) *b = 4; if (c) *c = 0; }
EXPORT const char* glfwGetVersionString(void) { return "3.4.0 NEXOR Android EGL"; }
EXPORT int glfwGetError(const char** d) { if (d) *d = NULL; return 0; }
EXPORT errfun glfwSetErrorCallback(errfun f) { errfun o = G.err; G.err = f; return o; }
EXPORT int glfwGetPlatform(void) { return 0x60005; }
EXPORT int glfwPlatformSupported(int p) { return p == 0x60005; }

// ---------- окно и контекст ----------
EXPORT void glfwDefaultWindowHints(void) {}
EXPORT void glfwWindowHint(int h, int v) {}
EXPORT void glfwWindowHintString(int h, const char* v) {}

EXPORT void* glfwCreateWindow(int width, int height, const char* title, void* monitor, void* share) {
    ELOG("glfwCreateWindow вызван (offscreen=%d, win=%p)", G.offscreen, (void*)G.win);
    G.dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (!eglInitialize(G.dpy, 0, 0)) { LOG("eglInitialize fail"); return NULL; }

    if (G.offscreen) {
        G.w = width > 0 ? width : 854;
        G.h = height > 0 ? height : 480;
        if ((uint32_t)G.w > nexor_frame_max_width) G.w = (int)nexor_frame_max_width;
        if ((uint32_t)G.h > nexor_frame_max_height) G.h = (int)nexor_frame_max_height;
        const EGLint pbuffer_attr[] = {
            EGL_RENDERABLE_TYPE, 0x40,
            EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE
        };
        EGLint configs = 0;
        if (!eglChooseConfig(G.dpy, pbuffer_attr, &G.cfg, 1, &configs) || configs < 1 ||
            pf_eglCreatePbufferSurface == NULL) {
            ELOG("MobileGlues has no EGL pbuffer config (error 0x%x)", eglGetError());
            return NULL;
        }
        const EGLint pbuffer_size[] = { EGL_WIDTH, G.w, EGL_HEIGHT, G.h, EGL_NONE };
        G.surf = pf_eglCreatePbufferSurface(G.dpy, G.cfg, pbuffer_size);
    } else {
        if (!G.win) { if (G.err) G.err(0x10008, "нет Android-поверхности"); return NULL; }
        const EGLint attr[] = { EGL_RENDERABLE_TYPE, 0x40, EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
            EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE };
        EGLint n = 0;
        if (!eglChooseConfig(G.dpy, attr, &G.cfg, 1, &n) || n < 1) { LOG("no egl config"); return NULL; }
        G.surf = eglCreateWindowSurface(G.dpy, G.cfg, G.win, NULL);
        G.w = width; G.h = height;
    }
    const EGLint c32[] = { 0x3098, 3, 0x30FB, 2, EGL_NONE };
    const EGLint c30[] = { 0x3098, 3, EGL_NONE };
    G.ctx = eglCreateContext(G.dpy, G.cfg, EGL_NO_CONTEXT, c32);
    if (G.ctx == EGL_NO_CONTEXT) G.ctx = eglCreateContext(G.dpy, G.cfg, EGL_NO_CONTEXT, c30);
    if (G.surf == EGL_NO_SURFACE || G.ctx == EGL_NO_CONTEXT) {
        ELOG("EGL surface/context create failed: 0x%x", eglGetError());
        return NULL;
    }
    G.created = 1;
    G.size_dirty = 1;
    G.vm.width = G.w; G.vm.height = G.h;
    ELOG("glfwCreateWindow ready %dx%d (offscreen=%d)", G.w, G.h, G.offscreen);
    if (nexor_ipc_fd >= 0) {
        const char ready[] = "GLFW_WINDOW_READY\n";
        (void)send(nexor_ipc_fd, ready, sizeof(ready) - 1, MSG_NOSIGNAL);
    }
    return &G;
}
EXPORT void glfwDestroyWindow(void* w) {
    if (!G.created) return;
    eglMakeCurrent(G.dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(G.dpy, G.ctx); eglDestroySurface(G.dpy, G.surf);
    G.created = 0;
}
static int g4_inited = 0;
static void g4_fbsize(int* w, int* h) { *w = G.w; *h = G.h; }
static void* g4_proc(const char* n) { return (void*) eglGetProcAddress(n); }
// gl4es (собран с NOEGL): ему нужен текущий контекст GLES, поэтому инициализируем после первого MakeCurrent
static void g4_init(void) {
    if (g4_inited || !G.gl_lib) return;
    void (*init)(void) = (void (*)(void)) dlsym(G.gl_lib, "initialize_gl4es");
    if (!init) return;
    g4_inited = 1;
    void (*sp)(void* (*)(const char*)) = (void (*)(void* (*)(const char*))) dlsym(G.gl_lib, "set_getprocaddress");
    void (*sf)(void (*)(int*, int*)) = (void (*)(void (*)(int*, int*))) dlsym(G.gl_lib, "set_getmainfbsize");
    if (sp) sp(g4_proc);
    if (sf) sf(g4_fbsize);
    init();
    LOG("gl4es initialised");
}
EXPORT void glfwMakeContextCurrent(void* w) {
    if (w) {   // поток рендера: приоритет выше обычного (как у UI-потоков Android), один раз на поток
        static __thread int prio_done = 0;
        if (!prio_done) { prio_done = 1; int r = setpriority(PRIO_PROCESS, (id_t) syscall(SYS_gettid), -4); ELOG("приоритет потока рендера: %s", r == 0 ? "-4" : "не удалось изменить"); }
    }
    if (w) { eglMakeCurrent(G.dpy, G.surf, G.surf, G.ctx); g4_init(); }
    else eglMakeCurrent(G.dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
}
EXPORT void* glfwGetCurrentContext(void) {
    return eglGetCurrentContext() != EGL_NO_CONTEXT ? (void*) &G : NULL; }
EXPORT void glfwSwapInterval(int i) { if (G.dpy) eglSwapInterval(G.dpy, i); }
static int g_fps = 0;
static double g_swapT = 0;                           // время внутри swap за период диагностики
static double g_lastFrame = 0;
EXPORT void smc_set_fps(int fps) { g_fps = fps; }

EXPORT void* glfwGetProcAddress(const char* name);
EXPORT void glfwSwapBuffers(void* w) {
    if (!G.created) return;
    if (G.offscreen) {
        double ts_frame = now();
        if (g4_inited) {
            static void (*pre_frame)(void) = NULL;
            static int looked_up = 0;
            if (!looked_up) { looked_up = 1; pre_frame = (void (*)(void))dlsym(G.gl_lib, "gl4es_pre_swap"); }
            if (pre_frame) pre_frame();
        }
        (void)nexor_publish_frame();
        if (g4_inited) {
            static void (*post_frame)(void) = NULL;
            static int post_looked_up = 0;
            if (!post_looked_up) { post_looked_up = 1; post_frame = (void (*)(void))dlsym(G.gl_lib, "gl4es_post_swap"); }
            if (post_frame) post_frame();
        }
        // Pbuffer has no Android BufferQueue; swap only advances the EGL surface
        // after the current image has already been copied into shared memory.
        if (eglSwapBuffers(G.dpy, G.surf) != EGL_TRUE) {
            ELOG("eglSwapBuffers on pbuffer returned 0x%x", eglGetError());
        }
        g_swapT += now() - ts_frame;
        if (g_fps > 0) {
            double target = 1.0 / g_fps, t = now(), wait = g_lastFrame + target - t;
            if (wait > 0 && wait < 0.2) usleep((useconds_t)(wait * 1e6));
            g_lastFrame = now();
        }
        return;
    }
    if (!G.win) { usleep(30000); return; }            // поверхность потеряна (приложение свёрнуто)
    if (G.surf_dirty && !OS_ON) {                      // вернулись: новая поверхность
        G.surf_dirty = 0;
        eglMakeCurrent(G.dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, G.ctx);
        if (G.surf != EGL_NO_SURFACE) eglDestroySurface(G.dpy, G.surf);
        G.surf = eglCreateWindowSurface(G.dpy, G.cfg, G.win, NULL);
        eglMakeCurrent(G.dpy, G.surf, G.surf, G.ctx);
        G.size_dirty = 1;
        LOG("поверхность пересоздана %dx%d", G.w, G.h);
    }
    double ts_swap = now();
    if (g4_inited) {
        static void (*pre)(void), (*post)(void); static int look = 0;
        if (!look) { look = 1; pre = (void (*)(void)) dlsym(G.gl_lib, "gl4es_pre_swap"); post = (void (*)(void)) dlsym(G.gl_lib, "gl4es_post_swap"); }
        if (pre) pre();
    }
    int swapped;
    swapped = eglSwapBuffers(G.dpy, G.surf);
    if (g4_inited) { static void (*post2)(void); static int l2 = 0; if (!l2) { l2 = 1; post2 = (void (*)(void)) dlsym(G.gl_lib, "gl4es_post_swap"); } if (post2) post2(); }
    if (swapped == EGL_FALSE && !OS_ON) G.surf_dirty = G.win ? 1 : 0;
    g_swapT += now() - ts_swap;
    if (g_fps > 0) {                                   // ограничение FPS (стабилизация производительности)
        double target = 1.0 / g_fps, t = now(), wait = g_lastFrame + target - t;
        if (wait > 0 && wait < 0.2) usleep((useconds_t) (wait * 1e6));
        g_lastFrame = now();
    }
    // диагностика размера: в первые 15 секунд игры пишем, какой размер видит каждый слой (игра, EGL, окно Android, viewport GL)
    {
        static double d0 = 0, dl = -10; static int dn = 0;
        double t = now();
        if (d0 == 0) d0 = t;
        if (t - d0 <= 15.0 && t - dl >= 1.5 && dn < 12) {
            dl = t; dn++;
            EGLint ew = -1, eh = -1; int vp[4] = {-1, -1, -1, -1}, sc[4] = {-1, -1, -1, -1};
            if (!OS_ON) {
                eglQuerySurface(G.dpy, G.surf, EGL_WIDTH, &ew); eglQuerySurface(G.dpy, G.surf, EGL_HEIGHT, &eh);
                void (*gi)(unsigned int, int*) = (void (*)(unsigned int, int*)) eglGetProcAddress("glGetIntegerv");
                if (gi) { gi(0x0BA2, vp); gi(0x0C10, sc); }
            }
            fprintf(stderr, "[NEXOR] Размер (%.1f с): окно для игры %dx%d | EGL %dx%d | Android-окно %dx%d | viewport %d,%d %dx%d | scissor %d,%d %dx%d\n",
                    t - d0, G.w, G.h, ew, eh, G.win ? ANativeWindow_getWidth(G.win) : -1, G.win ? ANativeWindow_getHeight(G.win) : -1,
                    vp[0], vp[1], vp[2], vp[3], sc[0], sc[1], sc[2], sc[3]);
            fflush(stderr);
        }
    }
    // диагностика: FPS и видеочип раз в 5 секунд пишем в game.log
    {
        static int frames = 0, info = 0; static double t5 = 0;
        frames++;
        double t = now();
        if (t5 == 0) t5 = t;
        if (t - t5 >= 5.0) {
            if (!info) {
                info = 1;
                const unsigned char* (*gs)(unsigned int) = (const unsigned char* (*)(unsigned int)) (OS_ON ? glfwGetProcAddress("glGetString") : (void*) eglGetProcAddress("glGetString"));
                if (gs) fprintf(stderr, "[NEXOR] GPU: %s | %s\n", (const char*) gs(0x1F01), (const char*) gs(0x1F02));
            }
            {
                double per = (t - t5) * 1000.0 / frames, sw = g_swapT * 1000.0 / frames;
                fprintf(stderr, "[NEXOR] FPS: %.1f (кадров %d за %.1f с) | на кадр %.0f мс: в swap/GPU %.0f мс, остальное (игра+GL-слой) %.0f мс\n",
                        frames / (t - t5), frames, t - t5, per, sw, per - sw);
                g_swapT = 0;
            }
            fflush(stderr);
            frames = 0; t5 = t;
        }
    }
}

EXPORT void* glfwGetProcAddress(const char* name) {
    void* p = G.gl_lib ? dlsym(G.gl_lib, name) : NULL;
    return p ? p : (void*) eglGetProcAddress(name);
}
EXPORT int glfwExtensionSupported(const char* e) { return 0; }

// ---------- события ----------
EXPORT void glfwPollEvents(void) {
    if (G.offscreen) nexor_poll_host_input();
    if (G.size_dirty) {
        G.size_dirty = 0;
        G.vm.width = G.w; G.vm.height = G.h;
        // Minecraft на каждое такое событие перестраивает открытый экран (поля ввода сбрасываются). Поверхность пересоздаётся и при открытии
        // клавиатуры, хотя размер тот же, поэтому событие отправляем, только если размер действительно изменился.
        static int last_w = -1, last_h = -1;
        if (G.w != last_w || G.h != last_h) {
            last_w = G.w; last_h = G.h;
            if (G.fbsize) G.fbsize(&G, G.w, G.h);
            if (G.size) G.size(&G, G.w, G.h);
        }
    }
    for (;;) {
        Ev e;
        pthread_mutex_lock(&qm);
        if (qh == qt) { pthread_mutex_unlock(&qm); break; }
        e = q[qh]; qh = (qh + 1) % QN;
        pthread_mutex_unlock(&qm);
        switch (e.type) {
            case 1: { int k = (int) e.a, act = e.c & 15, mods = e.c >> 4;
                if (k >= 0 && k < 512) G.keys[k] = (char) act;
                if (G.key) G.key(&G, k, (int) e.b, act, mods); break; }
            case 2: if (G.chr) G.chr(&G, (unsigned) e.a); if (G.chrmods) G.chrmods(&G, (unsigned) e.a, 0); break;
            case 3: G.cx = e.a; G.cy = e.b; if (G.cpos) G.cpos(&G, e.a, e.b); break;
            case 4: { int b = (int) e.a; if (b >= 0 && b < 16) G.mouse[b] = (char) e.c;
                if (G.mbtn) G.mbtn(&G, b, e.c, 0); break; }
            case 5: if (G.scroll) G.scroll(&G, e.a, e.b); break;
            case 6: if (G.focus) G.focus(&G, e.c); break;
            case 7: { // relative touch-look while GLFW_CURSOR_DISABLED is active
                if (G.cursor_mode == 0x34003) {
                    G.cx += e.a;
                    G.cy += e.b;
                } else {
                    G.cx = e.a;
                    G.cy = e.b;
                }
                if (G.cpos) G.cpos(&G, G.cx, G.cy);
                break;
            }
        }
    }
}
EXPORT void glfwWaitEvents(void) { usleep(2000); glfwPollEvents(); }
EXPORT void glfwWaitEventsTimeout(double t) { usleep(2000); glfwPollEvents(); }
EXPORT void glfwPostEmptyEvent(void) {}

#define SETCB(name, type, field) EXPORT type name(void* w, type f) { type o = G.field; G.field = f; return o; }
SETCB(glfwSetKeyCallback, keyfun, key)
SETCB(glfwSetCharCallback, charfun, chr)
SETCB(glfwSetCharModsCallback, charmodsfun, chrmods)
SETCB(glfwSetMouseButtonCallback, mbfun, mbtn)
SETCB(glfwSetCursorPosCallback, cposfun, cpos)
SETCB(glfwSetCursorEnterCallback, centerfun, center)
SETCB(glfwSetScrollCallback, scrollfun, scroll)
SETCB(glfwSetDropCallback, dropfun, drop)
SETCB(glfwSetWindowSizeCallback, sizefun, size)
SETCB(glfwSetFramebufferSizeCallback, sizefun, fbsize)
SETCB(glfwSetWindowPosCallback, sizefun, pos)
SETCB(glfwSetWindowFocusCallback, focusfun, focus)
SETCB(glfwSetWindowCloseCallback, closefun, close)
SETCB(glfwSetWindowIconifyCallback, centerfun, iconify)
SETCB(glfwSetWindowRefreshCallback, closefun, refresh)
SETCB(glfwSetWindowMaximizeCallback, centerfun, maximize)
SETCB(glfwSetWindowContentScaleCallback, scalefun, scale)

// GLFW 3.4/3.5 (LWJGL 3.4.x, игры 26.x): IME и прочее. Ввода IME нет, функции нужны лишь чтобы LWJGL нашёл их адреса
EXPORT void* glfwSetPreeditCallback(void* w, void* f) { return 0; }
EXPORT void* glfwSetIMEStatusCallback(void* w, void* f) { return 0; }
EXPORT void* glfwSetPreeditCandidateCallback(void* w, void* f) { return 0; }
EXPORT void glfwResetPreeditText(void* w) {}
EXPORT void glfwSetPreeditCursorRectangle(void* w, int x, int y, int cw, int ch) {}
EXPORT void glfwGetPreeditCursorRectangle(void* w, int* x, int* y, int* cw, int* ch) { if (x) *x = 0; if (y) *y = 0; if (cw) *cw = 0; if (ch) *ch = 0; }
EXPORT int glfwGetIMEStatus(void* w) { return 0; }
EXPORT const char* glfwGetPreeditCandidate(void* w, int i) { return 0; }
EXPORT void glfwInitVulkanLoader(void* f) {}
EXPORT void glfwSetX11SelectionString(const char* s) {}
EXPORT const char* glfwGetX11SelectionString(void) { return 0; }

// ---------- состояние окна ----------
EXPORT int glfwWindowShouldClose(void* w) { return G.should_close; }
EXPORT void glfwSetWindowShouldClose(void* w, int v) { G.should_close = v; }
EXPORT void glfwGetFramebufferSize(void* w, int* a, int* b) { if (a) *a = G.w; if (b) *b = G.h; }
EXPORT void glfwGetWindowSize(void* w, int* a, int* b) { if (a) *a = G.w; if (b) *b = G.h; }
EXPORT void glfwGetWindowPos(void* w, int* a, int* b) { if (a) *a = 0; if (b) *b = 0; }
EXPORT void glfwGetWindowFrameSize(void* w, int* l, int* t, int* r, int* b) { if (l) *l = 0; if (t) *t = 0; if (r) *r = 0; if (b) *b = 0; }
EXPORT void glfwGetWindowContentScale(void* w, float* x, float* y) { if (x) *x = 1.0f; if (y) *y = 1.0f; }
EXPORT void glfwSetWindowSize(void* w, int a, int b) {}
EXPORT void glfwSetWindowPos(void* w, int a, int b) {}
EXPORT void glfwSetWindowTitle(void* w, const char* t) {}
EXPORT void glfwSetWindowIcon(void* w, int n, const void* img) {}
EXPORT void glfwSetWindowSizeLimits(void* w, int a, int b, int c, int d) {}
EXPORT void glfwSetWindowAspectRatio(void* w, int a, int b) {}
EXPORT void glfwShowWindow(void* w) {}
EXPORT void glfwHideWindow(void* w) {}
EXPORT void glfwFocusWindow(void* w) {}
EXPORT void glfwMaximizeWindow(void* w) {}
EXPORT void glfwRestoreWindow(void* w) {}
EXPORT void glfwIconifyWindow(void* w) {}
EXPORT void glfwRequestWindowAttention(void* w) {}
EXPORT void glfwSetWindowAttrib(void* w, int a, int v) {}
EXPORT int glfwGetWindowAttrib(void* w, int a) {
    switch (a) { case 0x20001: return 1; case 0x20004: return 1; case 0x2000B: return 1; default: return 0; }
}
EXPORT void* glfwGetWindowMonitor(void* w) { return NULL; }
EXPORT void glfwSetWindowMonitor(void* w, void* m, int x, int y, int ww, int h, int r) {}
EXPORT void glfwSetWindowUserPointer(void* w, void* p) { G.user = p; }
EXPORT void* glfwGetWindowUserPointer(void* w) { return G.user; }

// ---------- мониторы ----------
EXPORT void* glfwGetPrimaryMonitor(void) { return &G.mon; }
EXPORT void** glfwGetMonitors(int* n) { if (n) *n = 1; G.monlist[0] = &G.mon; return G.monlist; }
EXPORT void glfwGetMonitorPos(void* m, int* x, int* y) { if (x) *x = 0; if (y) *y = 0; }
EXPORT void glfwGetMonitorPhysicalSize(void* m, int* x, int* y) { if (x) *x = 0; if (y) *y = 0; }
EXPORT void glfwGetMonitorContentScale(void* m, float* x, float* y) { if (x) *x = 1.0f; if (y) *y = 1.0f; }
EXPORT const char* glfwGetMonitorName(void* m) { return "Android"; }
EXPORT const VidMode* glfwGetVideoMode(void* m) { return &G.vm; }
EXPORT const VidMode* glfwGetVideoModes(void* m, int* n) { if (n) *n = 1; return &G.vm; }
EXPORT void* glfwSetMonitorCallback(void* f) { return NULL; }

// ---------- ввод ----------
EXPORT void glfwSetInputMode(void* w, int mode, int v) { if (mode == 0x33001) G.cursor_mode = v; }
EXPORT int glfwGetInputMode(void* w, int mode) { return mode == 0x33001 ? G.cursor_mode : 0; }
EXPORT int glfwRawMouseMotionSupported(void) { return 0; }
EXPORT int glfwGetKey(void* w, int k) { return (k >= 0 && k < 512) ? G.keys[k] : 0; }
EXPORT int glfwGetMouseButton(void* w, int b) { return (b >= 0 && b < 16) ? G.mouse[b] : 0; }
EXPORT void glfwGetCursorPos(void* w, double* x, double* y) { if (x) *x = G.cx; if (y) *y = G.cy; }
EXPORT void glfwSetCursorPos(void* w, double x, double y) { G.cx = x; G.cy = y; }
EXPORT const char* glfwGetKeyName(int k, int s) { return NULL; }
EXPORT int glfwGetKeyScancode(int k) { return k; }
EXPORT void* glfwCreateCursor(const void* img, int x, int y) { return (void*) 1; }
EXPORT void* glfwCreateStandardCursor(int s) { return (void*) 1; }
EXPORT void glfwDestroyCursor(void* c) {}
EXPORT void glfwSetCursor(void* w, void* c) {}
EXPORT void glfwSetClipboardString(void* w, const char* s) { free(G.clip); G.clip = s ? strdup(s) : NULL; }
EXPORT const char* glfwGetClipboardString(void* w) { return G.clip ? G.clip : ""; }

// ---------- время ----------
EXPORT double glfwGetTime(void) { return now() + G.toff; }
EXPORT void glfwSetTime(double t) { G.toff = t - now(); }
EXPORT uint64_t glfwGetTimerValue(void) { return (uint64_t) (now() * 1e9); }
EXPORT uint64_t glfwGetTimerFrequency(void) { return 1000000000ULL; }

// ---------- прочее ----------
EXPORT int glfwJoystickPresent(int j) { return 0; }
EXPORT int glfwJoystickIsGamepad(int j) { return 0; }
EXPORT const char* glfwGetJoystickName(int j) { return NULL; }
EXPORT const char* glfwGetJoystickGUID(int j) { return NULL; }
EXPORT const float* glfwGetJoystickAxes(int j, int* n) { if (n) *n = 0; return NULL; }
EXPORT const unsigned char* glfwGetJoystickButtons(int j, int* n) { if (n) *n = 0; return NULL; }
EXPORT const unsigned char* glfwGetJoystickHats(int j, int* n) { if (n) *n = 0; return NULL; }
EXPORT const char* glfwGetGamepadName(int j) { return NULL; }
EXPORT int glfwGetGamepadState(int j, void* s) { return 0; }
EXPORT int glfwUpdateGamepadMappings(const char* s) { return 1; }
EXPORT void* glfwSetJoystickCallback(void* f) { return NULL; }
EXPORT int glfwVulkanSupported(void) { return 0; }
EXPORT const char** glfwGetRequiredInstanceExtensions(uint32_t* c) { if (c) *c = 0; return NULL; }

// ---------- дополнительные заглушки (нужны LWJGL 3.3.3 при загрузке) ----------
EXPORT void glfwInitAllocator(const void* a) { (void)a; }
EXPORT const void* glfwGetGammaRamp(void* m) { (void)m; return NULL; }
EXPORT void glfwSetGamma(void* m, float g) { (void)m; (void)g; }
EXPORT void glfwSetGammaRamp(void* m, const void* r) { (void)m; (void)r; }
EXPORT void* glfwGetInstanceProcAddress(void* i, const char* n) { (void)i; (void)n; return NULL; }
EXPORT void* glfwGetJoystickUserPointer(int j) { (void)j; return NULL; }
EXPORT void glfwSetJoystickUserPointer(int j, void* p) { (void)j; (void)p; }
static void* g_monptr;
EXPORT void* glfwGetMonitorUserPointer(void* m) { (void)m; return g_monptr; }
EXPORT void glfwSetMonitorUserPointer(void* m, void* p) { (void)m; g_monptr = p; }
EXPORT void glfwGetMonitorWorkarea(void* m, int* x, int* y, int* w, int* h) {
    (void)m; if (x) *x = 0; if (y) *y = 0; if (w) *w = G.w; if (h) *h = G.h;
}
EXPORT int glfwGetPhysicalDevicePresentationSupport(void* i, void* d, unsigned q) { (void)i; (void)d; (void)q; return 0; }
EXPORT int glfwCreateWindowSurface(void* i, void* w, const void* a, void* s) { (void)i; (void)w; (void)a; (void)s; return -7; }
EXPORT float glfwGetWindowOpacity(void* w) { (void)w; return 1.0f; }
EXPORT void glfwSetWindowOpacity(void* w, float o) { (void)w; (void)o; }
EXPORT const char* glfwGetWindowTitle(void* w) { (void)w; return "Minecraft"; }

EXPORT int smc_cursor_mode(void) { return G.cursor_mode; }
