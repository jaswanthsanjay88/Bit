#pragma once
#include <stdint.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

#define BITNET_API __attribute__((visibility("default")))

typedef void (*bn_token_callback_fn)(const char * piece, void * user_data);
typedef void * bn_context_t;

BITNET_API bn_context_t bn_load(const char * path, int32_t n_ctx, int32_t n_threads);
BITNET_API bn_context_t bn_load_fd(int32_t fd, int32_t n_ctx, int32_t n_threads);
BITNET_API int32_t bn_generate(bn_context_t ctx, const char * prompt, int32_t max_tokens, bn_token_callback_fn callback, void * user_data);
BITNET_API void bn_reset(bn_context_t ctx);
BITNET_API void bn_free(bn_context_t ctx);

#ifdef __cplusplus
}
#endif
