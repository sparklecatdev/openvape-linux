#ifndef VAPE421_POSIX_COMPAT_H
#define VAPE421_POSIX_COMPAT_H

/* Small compatibility surface for the shared, platform-neutral JVMTI code.
 * No emulation of Win32 windows, messages, input, or process injection. */
#include <pthread.h>
#include <stdlib.h>
#include <wchar.h>

typedef void *HMODULE;
typedef int LONG;
typedef size_t SIZE_T;
typedef pthread_rwlock_t SRWLOCK;
#define SRWLOCK_INIT PTHREAD_RWLOCK_INITIALIZER
#define AcquireSRWLockExclusive(lock) pthread_rwlock_wrlock(lock)
#define ReleaseSRWLockExclusive(lock) pthread_rwlock_unlock(lock)
#define AcquireSRWLockShared(lock) pthread_rwlock_rdlock(lock)
#define ReleaseSRWLockShared(lock) pthread_rwlock_unlock(lock)
#define HEAP_ZERO_MEMORY 1
#define GetProcessHeap() NULL
static inline void *HeapAlloc(void *heap, int flags, size_t bytes) {
    (void)heap;
    return flags & HEAP_ZERO_MEMORY ? calloc(1, bytes) : malloc(bytes);
}
static inline void HeapFree(void *heap, int flags, void *memory) {
    (void)heap; (void)flags;
    free(memory);
}
static inline LONG InterlockedExchange(volatile LONG *value, LONG next) {
    return __atomic_exchange_n(value, next, __ATOMIC_SEQ_CST);
}
static inline LONG InterlockedCompareExchange(
        volatile LONG *value, LONG next, LONG expected) {
    __atomic_compare_exchange_n(value, &expected, next, 0,
            __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
    return expected;
}
#endif
