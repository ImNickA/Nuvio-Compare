#pragma once
#include <stdint.h>
int compareFrame(const char *path);
int compareMP4(const char *input, const char *output, int (^cancelled)(void));
