// Crystal Bells v24, SPACES: the convolution reverb's native part.
//
// The engine is HiFi-LoFi's FFTConvolver (MIT, vendored unchanged in fftconvolver/, see VENDORED.txt): a
// TwoStageFFTConvolver per output channel, a short head block on the audio thread (no latency) and a long tail block
// whose bulk work runs in a background thread, exactly as the library's own hooks (startBackgroundProcessing /
// waitForBackgroundProcessing) intend. One input (the bells, mono), two outputs (the space's left and right IR).
//
// The result does not depend on the thread: the audio thread waits for the tail only at the block boundary where the
// library needs it, so a take rendered offline is sample for sample what was heard.

#include <jni.h>
#include <condition_variable>
#include <mutex>
#include <thread>
#include <vector>
#include <sys/resource.h>

#include "fftconvolver/TwoStageFFTConvolver.h"

namespace {

class Channel : public fftconvolver::TwoStageFFTConvolver {
public:
    // the worker is made here, where the instance is made (never on the audio thread)
    Channel() { worker_ = std::thread([this] { run(); }); }
    ~Channel() override {
        {
            std::lock_guard<std::mutex> g(m_);
            quit_ = true;
        }
        cv_.notify_all();
        if (worker_.joinable()) worker_.join();
    }

protected:
    void startBackgroundProcessing() override {
        {
            std::lock_guard<std::mutex> g(m_);
            work_ = true;
        }
        cv_.notify_one();
    }

    void waitForBackgroundProcessing() override {
        std::unique_lock<std::mutex> l(m_);
        done_.wait(l, [this] { return !work_; });
    }

private:
    void run() {
        // just below the audio thread (THREAD_PRIORITY_AUDIO = -16); refused on a desktop, which does not matter
        setpriority(PRIO_PROCESS, 0, -16);
        std::unique_lock<std::mutex> l(m_);
        while (true) {
            cv_.wait(l, [this] { return work_ || quit_; });
            if (quit_) return;
            l.unlock();
            doBackgroundProcessing();
            l.lock();
            work_ = false;
            done_.notify_all();
        }
    }

    std::thread worker_;
    std::mutex m_;
    std::condition_variable cv_;
    std::condition_variable done_;
    bool work_ = false;
    bool quit_ = false;
};

struct Space {
    Channel left, right;
    size_t length = 0;
};

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_mantra_player_ConvolverNative_create(JNIEnv* env, jclass, jfloatArray irL, jfloatArray irR, jint n,
                                              jint head, jint tail) {
    std::vector<float> l(n), r(n);
    env->GetFloatArrayRegion(irL, 0, n, l.data());
    env->GetFloatArrayRegion(irR, 0, n, r.data());
    auto* s = new Space();
    s->length = static_cast<size_t>(n);
    if (!s->left.init(head, tail, l.data(), n) || !s->right.init(head, tail, r.data(), n)) {
        delete s;
        return 0;
    }
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL
Java_com_mantra_player_ConvolverNative_process(JNIEnv* env, jclass, jlong h, jfloatArray input, jfloatArray outL,
                                               jfloatArray outR, jint n) {
    auto* s = reinterpret_cast<Space*>(h);
    if (s == nullptr || n <= 0) return;
    // no copies and no allocation on the audio thread: the arrays are pinned for the length of the call
    auto* in = static_cast<float*>(env->GetPrimitiveArrayCritical(input, nullptr));
    auto* ol = static_cast<float*>(env->GetPrimitiveArrayCritical(outL, nullptr));
    auto* orr = static_cast<float*>(env->GetPrimitiveArrayCritical(outR, nullptr));
    if (in != nullptr && ol != nullptr && orr != nullptr) {
        s->left.process(in, ol, static_cast<size_t>(n));
        s->right.process(in, orr, static_cast<size_t>(n));
    }
    if (orr != nullptr) env->ReleasePrimitiveArrayCritical(outR, orr, 0);
    if (ol != nullptr) env->ReleasePrimitiveArrayCritical(outL, ol, 0);
    if (in != nullptr) env->ReleasePrimitiveArrayCritical(input, in, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_mantra_player_ConvolverNative_destroy(JNIEnv*, jclass, jlong h) {
    delete reinterpret_cast<Space*>(h);
}

}  // extern "C"
