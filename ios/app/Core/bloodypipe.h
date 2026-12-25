// What `ios/exports.blood` exports, and what it asks of the host.
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

uint64_t bloodypipe_open(void);
bool bloodypipe_step(uint64_t app, const uint8_t *event, size_t event_len, const uint8_t *body, size_t body_len);
