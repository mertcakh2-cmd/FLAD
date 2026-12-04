#include <stdio.h>
#include <stdlib.h>

const char* flad_native_status(void) {
    return "FLAD native layer initialized";
}

int flad_check_file(const char* path) {
    if (path == NULL) {
        return 0;
    }

    FILE* file = fopen(path, "r");

    if (file == NULL) {
        return 0;
    }

    fclose(file);
    return 1;
}
