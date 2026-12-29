// Multi-threaded C++ trainer for FNLM1 (FastIOS Neural Language Model v1, INT8 Quantized)
// Architecture:
//   - Vocab V = 8192 (sorted by frequency), Embedding D = 64, Hidden H = 128, Context K = 6
//   - Context encoder: ctx[d] = sum_{k=0..5} P[k][d] * E_in[w_{-(k+1)}][d]
//   - Residual MLP:    h1 = ReLU(W1 * ctx + b1), h = LayerNorm(ctx + W2 * h1 + b2)
//   - Output logits:   logit(c) = dot(h, E_out[c]) + b_out[c]
//   - Trained with Sampled Softmax (16 negatives), Cosine LR, OpenMP Hogwild SGD
//   - Exports per-row symmetric INT8 quantized binary FNLM1 (~1.3 MB) for Android mmap!

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iostream>
#include <random>
#include <sstream>
#include <string>
#include <vector>
#include <omp.h>

static constexpr int D = 64;
static constexpr int H = 128;
static constexpr int K = 6;
static constexpr int NEG_K = 16;

struct Sample {
    int target;
    int ctx_len;
    int ctx[K]; // ctx[0] = prev1 (closest), ctx[1] = prev2, ...
};

inline float fast_clip(float x, float lo, float hi) {
    return x < lo ? lo : (x > hi ? hi : x);
}

int main(int argc, char** argv) {
    const std::string vocab_path = argc > 1 ? argv[1] : "/tmp/fnlm_vocab.txt";
    const std::string seqs_path  = argc > 2 ? argv[2] : "/tmp/fnlm_seqs.txt";
    const std::string out_path   = argc > 3 ? argv[3] : "app/src/main/assets/neural_lm_int8.bin";
    const int epochs             = argc > 4 ? std::stoi(argv[4]) : 14;

    std::vector<std::string> vocab;
    {
        std::ifstream vf(vocab_path);
        std::string w;
        while (std::getline(vf, w)) {
            if (!w.empty()) vocab.push_back(w);
        }
    }
    const int V = (int)vocab.size();
    std::cout << "Loaded vocab V=" << V << "\n";

    std::vector<Sample> samples;
    samples.reserve(120000);
    {
        std::ifstream sf(seqs_path);
        std::string line;
        std::vector<int> toks;
        while (std::getline(sf, line)) {
            toks.clear();
            std::istringstream iss(line);
            int id;
            while (iss >> id) {
                if (id >= 0 && id < V) toks.push_back(id);
            }
            for (int i = 1; i < (int)toks.size(); ++i) {
                Sample s{};
                s.target = toks[i];
                s.ctx_len = std::min(K, i);
                for (int k = 0; k < s.ctx_len; ++k) {
                    s.ctx[k] = toks[i - 1 - k];
                }
                samples.push_back(s);
            }
        }
    }
    std::cout << "Built " << samples.size() << " training pairs\n";

    // Build unigram^0.75 negative sampling table
    std::vector<double> counts(V, 1.0);
    for (const auto& s : samples) counts[s.target] += 1.0;
    std::vector<double> cdf(V, 0.0);
    double total = 0.0;
    for (int i = 0; i < V; ++i) {
        total += std::pow(counts[i], 0.75);
        cdf[i] = total;
    }
    for (int i = 0; i < V; ++i) cdf[i] /= total;

    // Allocate parameters
    std::vector<float> E_in((size_t)V * D);
    std::vector<float> E_out((size_t)V * D);
    std::vector<float> b_out(V, 0.0f);
    std::vector<float> P(K * D);
    std::vector<float> W1(H * D);
    std::vector<float> b1(H, 0.0f);
    std::vector<float> W2(D * H);
    std::vector<float> b2(D, 0.0f);

    std::mt19937 rng(42);
    std::normal_distribution<float> nd_emb(0.0f, 0.08f);
    std::normal_distribution<float> nd_w1(0.0f, std::sqrt(2.0f / D));
    std::normal_distribution<float> nd_w2(0.0f, std::sqrt(1.0f / H) * 0.5f);

    for (auto& x : E_in) x = nd_emb(rng);
    for (auto& x : E_out) x = nd_emb(rng);
    // Initialize positional weights with recency decay (closest word strongest)
    const float pos_init[K] = {1.0f, 0.65f, 0.40f, 0.25f, 0.16f, 0.10f};
    for (int k = 0; k < K; ++k) {
        for (int d = 0; d < D; ++d) P[k * D + d] = pos_init[k];
    }
    for (auto& x : W1) x = nd_w1(rng);
    for (auto& x : W2) x = nd_w2(rng);

    std::vector<int> order(samples.size());
    for (size_t i = 0; i < samples.size(); ++i) order[i] = (int)i;

    const float lr_start = 0.045f;
    const float lr_end   = 0.004f;
    const float wd       = 1e-5f;

    for (int ep = 0; ep < epochs; ++ep) {
        std::shuffle(order.begin(), order.end(), rng);
        float progress = (float)ep / std::max(1, epochs - 1);
        float lr = lr_end + 0.5f * (lr_start - lr_end) * (1.0f + std::cos(3.14159265f * progress));

        double total_loss = 0.0;
        long long total_top1 = 0;

        #pragma omp parallel reduction(+:total_loss, total_top1)
        {
            std::mt19937 trng(1337 + ep * 100 + omp_get_thread_num());
            std::uniform_real_distribution<double> ud(0.0, 1.0);

            float ctx[D];
            float h1[H];
            float pre_ln[D];
            float h[D];
            float g_h[D];
            float g_pre_ln[D];
            float g_h1[H];
            float g_ctx[D];
            int cand[NEG_K + 1];
            float logits[NEG_K + 1];
            float probs[NEG_K + 1];

            #pragma omp for schedule(static)
            for (int idx = 0; idx < (int)order.size(); ++idx) {
                const Sample& s = samples[order[idx]];

                // 1. Context sum
                std::memset(ctx, 0, sizeof(ctx));
                for (int k = 0; k < s.ctx_len; ++k) {
                    const float* e = &E_in[(size_t)s.ctx[k] * D];
                    const float* pk = &P[k * D];
                    for (int d = 0; d < D; ++d) ctx[d] += pk[d] * e[d];
                }

                // 2. Hidden ReLU
                for (int j = 0; j < H; ++j) {
                    const float* w = &W1[j * D];
                    float sum = b1[j];
                    for (int d = 0; d < D; ++d) sum += w[d] * ctx[d];
                    h1[j] = sum > 0.0f ? sum : 0.0f;
                }

                // 3. Residual + LayerNorm
                float mean = 0.0f;
                for (int d = 0; d < D; ++d) {
                    const float* w = &W2[d * H];
                    float sum = ctx[d] + b2[d];
                    for (int j = 0; j < H; ++j) sum += w[j] * h1[j];
                    pre_ln[d] = sum;
                    mean += sum;
                }
                mean /= D;
                float var = 0.0f;
                for (int d = 0; d < D; ++d) {
                    float diff = pre_ln[d] - mean;
                    var += diff * diff;
                }
                float inv_std = 1.0f / std::sqrt(var / D + 1e-5f);
                for (int d = 0; d < D; ++d) h[d] = (pre_ln[d] - mean) * inv_std;

                // 4. Sampled Softmax (1 positive + NEG_K negatives)
                cand[0] = s.target;
                for (int m = 1; m <= NEG_K; ++m) {
                    double r = ud(trng);
                    int neg = (int)(std::lower_bound(cdf.begin(), cdf.end(), r) - cdf.begin());
                    if (neg >= V) neg = V - 1;
                    if (neg == s.target) neg = (neg + 1) % V;
                    cand[m] = neg;
                }

                float max_l = -1e9f;
                for (int m = 0; m <= NEG_K; ++m) {
                    const float* eo = &E_out[(size_t)cand[m] * D];
                    float dot = b_out[cand[m]];
                    for (int d = 0; d < D; ++d) dot += h[d] * eo[d];
                    logits[m] = dot;
                    if (dot > max_l) max_l = dot;
                }
                float sum_exp = 0.0f;
                for (int m = 0; m <= NEG_K; ++m) {
                    probs[m] = std::exp(logits[m] - max_l);
                    sum_exp += probs[m];
                }
                for (int m = 0; m <= NEG_K; ++m) probs[m] /= sum_exp;

                total_loss += -std::log(std::max(1e-7f, probs[0]));
                bool best = true;
                for (int m = 1; m <= NEG_K; ++m) if (logits[m] >= logits[0]) { best = false; break; }
                if (best) total_top1++;

                // 5. Backprop output layer
                std::memset(g_h, 0, sizeof(g_h));
                for (int m = 0; m <= NEG_K; ++m) {
                    float g = probs[m] - (m == 0 ? 1.0f : 0.0f);
                    float* eo = &E_out[(size_t)cand[m] * D];
                    b_out[cand[m]] -= lr * g;
                    for (int d = 0; d < D; ++d) {
                        float eod = eo[d];
                        g_h[d] += g * eod;
                        eo[d] = eod - lr * (g * h[d] + wd * eod);
                    }
                }

                // 6. Backprop LayerNorm
                float sum_gh = 0.0f, sum_gh_h = 0.0f;
                for (int d = 0; d < D; ++d) {
                    sum_gh += g_h[d];
                    sum_gh_h += g_h[d] * h[d];
                }
                for (int d = 0; d < D; ++d) {
                    g_pre_ln[d] = inv_std * (g_h[d] - (sum_gh + h[d] * sum_gh_h) / D);
                }

                // 7. Backprop W2, b2, residual -> g_ctx & g_h1
                std::memset(g_h1, 0, sizeof(g_h1));
                for (int d = 0; d < D; ++d) {
                    float gd = g_pre_ln[d];
                    g_ctx[d] = gd;
                    b2[d] -= lr * gd;
                    float* w = &W2[d * H];
                    for (int j = 0; j < H; ++j) {
                        float wdj = w[j];
                        g_h1[j] += gd * wdj;
                        w[j] = wdj - lr * (gd * h1[j] + wd * wdj);
                    }
                }

                // 8. Backprop ReLU & W1, b1 -> g_ctx
                for (int j = 0; j < H; ++j) {
                    if (h1[j] <= 0.0f) continue;
                    float gj = g_h1[j];
                    b1[j] -= lr * gj;
                    float* w = &W1[j * D];
                    for (int d = 0; d < D; ++d) {
                        float wjd = w[d];
                        g_ctx[d] += gj * wjd;
                        w[d] = wjd - lr * (gj * ctx[d] + wd * wjd);
                    }
                }

                // 9. Backprop into P and E_in
                for (int k = 0; k < s.ctx_len; ++k) {
                    float* e = &E_in[(size_t)s.ctx[k] * D];
                    float* pk = &P[k * D];
                    for (int d = 0; d < D; ++d) {
                        float gd = g_ctx[d];
                        float ed = e[d];
                        float pd = pk[d];
                        pk[d] = fast_clip(pd - lr * 0.25f * gd * ed, 0.02f, 2.5f);
                        e[d] = ed - lr * (gd * pd + wd * ed);
                    }
                }
            }
        }
        std::printf("Epoch %2d/%d | lr=%.4f | loss=%.4f | sampled-top1=%.1f%%\n",
                    ep + 1, epochs, lr, total_loss / samples.size(), 100.0 * total_top1 / samples.size());
    }

    // Quantize E_in and E_out per-row to symmetric INT8
    std::vector<float> e_in_scales(V);
    std::vector<int8_t> e_in_q((size_t)V * D);
    std::vector<float> e_out_scales(V);
    std::vector<int8_t> e_out_q((size_t)V * D);

    auto quantize_matrix = [&](const std::vector<float>& src, std::vector<float>& scales, std::vector<int8_t>& dst) {
        for (int r = 0; r < V; ++r) {
            float max_abs = 1e-6f;
            for (int d = 0; d < D; ++d) {
                float a = std::fabs(src[(size_t)r * D + d]);
                if (a > max_abs) max_abs = a;
            }
            float sc = max_abs / 127.0f;
            scales[r] = sc;
            float inv = 127.0f / max_abs;
            for (int d = 0; d < D; ++d) {
                int q = (int)std::lround(src[(size_t)r * D + d] * inv);
                if (q > 127) q = 127;
                if (q < -127) q = -127;
                dst[(size_t)r * D + d] = (int8_t)q;
            }
        }
    };
    quantize_matrix(E_in, e_in_scales, e_in_q);
    quantize_matrix(E_out, e_out_scales, e_out_q);

    // Export FNLM1 binary format (Little-Endian):
    // Header (32 bytes):
    //   magic[4] = "FNLM" (actually "FNL1")
    //   u32 V, u32 D, u32 H, u32 K, u32 vocabPoolOffset, u32 reserved1, u32 reserved2
    // Tables:
    //   P[K*D] float32
    //   W1[H*D] float32, b1[H] float32
    //   W2[D*H] float32, b2[D] float32
    //   b_out[V] float32
    //   e_in_scales[V] float32, e_in_q[V*D] int8
    //   e_out_scales[V] float32, e_out_q[V*D] int8
    //   vocabPool: V entries of [len u8][utf8 bytes]
    std::ofstream out(out_path, std::ios::binary);
    if (!out) {
        std::cerr << "Failed to open output " << out_path << "\n";
        return 1;
    }

    uint32_t header_size = 32;
    uint32_t weights_bytes =
        (K * D + H * D + H + D * H + D + V) * 4u +
        (V * 4u + V * D) * 2u;
    uint32_t vocab_offset = header_size + weights_bytes;

    const char magic[4] = {'F', 'N', 'L', '1'};
    uint32_t hdr[7] = {(uint32_t)V, (uint32_t)D, (uint32_t)H, (uint32_t)K, vocab_offset, 0u, 0u};
    out.write(magic, 4);
    out.write(reinterpret_cast<const char*>(hdr), sizeof(hdr));
    out.write(reinterpret_cast<const char*>(P.data()), P.size() * 4);
    out.write(reinterpret_cast<const char*>(W1.data()), W1.size() * 4);
    out.write(reinterpret_cast<const char*>(b1.data()), b1.size() * 4);
    out.write(reinterpret_cast<const char*>(W2.data()), W2.size() * 4);
    out.write(reinterpret_cast<const char*>(b2.data()), b2.size() * 4);
    out.write(reinterpret_cast<const char*>(b_out.data()), b_out.size() * 4);
    out.write(reinterpret_cast<const char*>(e_in_scales.data()), e_in_scales.size() * 4);
    out.write(reinterpret_cast<const char*>(e_in_q.data()), e_in_q.size());
    out.write(reinterpret_cast<const char*>(e_out_scales.data()), e_out_scales.size() * 4);
    out.write(reinterpret_cast<const char*>(e_out_q.data()), e_out_q.size());

    for (const auto& w : vocab) {
        uint8_t len = (uint8_t)std::min<size_t>(255, w.size());
        out.write(reinterpret_cast<const char*>(&len), 1);
        out.write(w.data(), len);
    }
    out.close();

    std::ifstream check(out_path, std::ios::binary | std::ios::ate);
    std::cout << "Exported FNLM1 INT8 model to " << out_path << " (" << (check.tellg() / 1024.0) << " KB)\n";
    return 0;
}
