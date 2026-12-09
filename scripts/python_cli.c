/* Android native command-line launcher for the official CPython runtime. */
#include <Python.h>
int main(int argc, char **argv) {
    return Py_BytesMain(argc, argv);
}
