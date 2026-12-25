// Checks the i8mm code for ternary (Q2_0) weights in ggml-cpu/repack.cpp against plain
// arithmetic, for even and odd numbers of tokens, one and several threads.
//
// It needs an arm64 CPU with i8mm, or qemu-user on a PC:
//   build ggml with GGML_CPU_ARM_ARCH=armv8.2-a+dotprod+i8mm+fp16, link this file to it, then
//   qemu-aarch64 -cpu max ./ternary_kernel_test
#include "ggml-alloc.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"
#include "ggml.h"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <vector>

static ggml_backend_buffer_type_t repacking(ggml_backend_t cpu) {
    ggml_backend_dev_t dev = ggml_backend_get_device(cpu);
    auto extra = (ggml_backend_dev_get_extra_bufts_t) ggml_backend_reg_get_proc_address(
        ggml_backend_dev_backend_reg(dev), "ggml_backend_dev_get_extra_bufts");
    for (auto * type = extra ? extra(dev) : nullptr; type && *type; type++) {
        if (!strcmp(ggml_backend_buft_name(*type), "CPU_REPACK")) return *type;
    }
    return nullptr;
}

// The relative error of `rows` x `cols` ternary weights times `tokens` inputs.
static double error_of(int cols, int rows, int tokens, int threads) {
    std::vector<float> w(cols * rows), x(cols * tokens), y(rows * tokens);
    float scale = 1;
    for (size_t i = 0; i < w.size(); i++) {
        if (i % 64 == 0) scale = 0.005f + 0.0001f * (rand() % 400);
        w[i] = (rand() % 3 - 1) * scale;
    }
    for (float & v : x) v = rand() / (float) RAND_MAX - 0.5f;
    std::vector<char> packed(ggml_row_size(GGML_TYPE_Q2_0, cols) * rows);
    ggml_quantize_chunk(GGML_TYPE_Q2_0, w.data(), packed.data(), 0, rows, cols, nullptr);

    ggml_backend_t cpu = ggml_backend_cpu_init();
    ggml_backend_cpu_set_n_threads(cpu, threads);
    ggml_context * weights = ggml_init({ ggml_tensor_overhead() * 4, nullptr, true });
    ggml_tensor * W = ggml_new_tensor_2d(weights, GGML_TYPE_Q2_0, cols, rows);
    ggml_backend_buffer_t buffer = ggml_backend_alloc_ctx_tensors_from_buft(weights, repacking(cpu));
    ggml_backend_tensor_set(W, packed.data(), 0, packed.size());

    ggml_context * ctx = ggml_init({ ggml_tensor_overhead() * 16 + ggml_graph_overhead(), nullptr, true });
    ggml_tensor * X = ggml_new_tensor_2d(ctx, GGML_TYPE_F32, cols, tokens);
    ggml_tensor * Y = ggml_mul_mat(ctx, W, X);
    ggml_cgraph * graph = ggml_new_graph(ctx);
    ggml_build_forward_expand(graph, Y);
    ggml_gallocr_t space = ggml_gallocr_new(ggml_backend_cpu_buffer_type());
    ggml_gallocr_alloc_graph(space, graph);
    ggml_backend_tensor_set(X, x.data(), 0, x.size() * sizeof(float));
    ggml_backend_graph_compute(cpu, graph);
    ggml_backend_tensor_get(Y, y.data(), 0, y.size() * sizeof(float));

    double off = 0, all = 0;
    for (int t = 0; t < tokens; t++) for (int r = 0; r < rows; r++) {
        double want = 0;
        for (int i = 0; i < cols; i++) want += (double) w[r * cols + i] * x[t * cols + i];
        off += (want - y[t * rows + r]) * (want - y[t * rows + r]);
        all += want * want;
    }
    ggml_gallocr_free(space); ggml_free(ctx); ggml_backend_buffer_free(buffer); ggml_free(weights); ggml_backend_free(cpu);
    return std::sqrt(off / all);
}

int main() {
    if (!ggml_cpu_has_matmul_int8()) { puts("no i8mm here: nothing to test"); return 1; }
    int bad = 0;
    for (int cols : { 64, 512, 2560 }) for (int rows : { 4, 100, 256 }) for (int tokens : { 1, 3, 4, 13 }) for (int threads : { 1, 3 }) {
        const double error = error_of(cols, rows, tokens, threads);
        // The inputs are rounded to 8 bits; that alone is up to about one percent.
        const bool ok = error < 0.02;
        if (!ok) { printf("FAIL %d x %d, %d tokens, %d threads: %.4f\n", cols, rows, tokens, threads, error); bad++; }
    }
    puts(bad ? "FAILED" : "ALL PASSED");
    return bad;
}
