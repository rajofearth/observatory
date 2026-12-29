#ifndef OBS_JOURNAL_CODEC_H
#define OBS_JOURNAL_CODEC_H
#include <stddef.h>
#include <wchar.h>
#include <stdint.h>
#define OBS_MAX_HEX 65536
#define OBS_MAX_PLAIN 8192
/* Collector writes lowercase hex DPAPI blob + newline. No trailing whitespace. */
int obs_decode_hex(const uint8_t *line,size_t n,uint8_t *out,size_t cap,size_t *written);
int obs_valid_day_ascii(const wchar_t *day);
int obs_plain_json_record(const uint8_t *plain,size_t n);
#endif
