# Changelog

[babashka.sqlite](https://github.com/babashka/babashka.sqlite): use SQLite
from babashka and JVM Clojure through [babashka.ffi](https://github.com/babashka/ffi).

## 0.1.0

First Clojars release of `babashka.sqlite`. It runs in babashka builds that include
`babashka.ffi` and on JVM Clojure with babashka.ffi as a dependency. It uses
the SQLite library that ships with macOS, Linux and Windows.

Improvements in this release:

- [#10](https://github.com/babashka/babashka.sqlite/issues/10): a string parameter with a NUL character binds all of its bytes
- [#12](https://github.com/babashka/babashka.sqlite/pull/12): a failed SQLite call throws an `ex-info` with the extended result code in `:code` and its name in `:code-name`
- [#13](https://github.com/babashka/babashka.sqlite/pull/13): a connection reuses the prepared statements of up to 128 SQL strings
