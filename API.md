# Table of contents
-  [`babashka.sqlite`](#babashka.sqlite)  - Use SQLite from babashka through babashka.ffi.
    -  [`close!`](#babashka.sqlite/close!) - Closes conn and releases its prepared statements and registered functions.
    -  [`create-aggregate!`](#babashka.sqlite/create-aggregate!) - Registers a reduce-style aggregate on conn.
    -  [`create-function!`](#babashka.sqlite/create-function!) - Registers f on conn as a SQL function.
    -  [`execute!`](#babashka.sqlite/execute!) - Runs a statement and returns {:rows-changed n :last-insert-rowid id}.
    -  [`interrupt!`](#babashka.sqlite/interrupt!) - Interrupts the running query on conn.
    -  [`open`](#babashka.sqlite/open) - Opens a connection to the database file at path, or to a new in-memory database if path is nil.
    -  [`query`](#babashka.sqlite/query) - Runs a query and returns a vector of maps.
    -  [`version`](#babashka.sqlite/version) - Returns the SQLite library version.
    -  [`with-conn`](#babashka.sqlite/with-conn) - Opens a connection to path for body and closes it after body finishes.
    -  [`with-transaction`](#babashka.sqlite/with-transaction) - Evaluates body in an immediate transaction on conn.

-----
# <a name="babashka.sqlite">babashka.sqlite</a>


Use SQLite from babashka through babashka.ffi. Pass SQL as a string or
as a [sql & params] vector:

    (require '[babashka.sqlite :as sq])
    (sq/query "app.db" ["select * from users where name = ?" "rich"])

A string file path opens and closes a connection for each call. nil uses an
in-memory database. Keep one connection open for multiple operations:

    (sq/with-conn [db "app.db"]
      (sq/execute! db "create table t (i integer, s text)")
      (sq/query db "select * from t"))

query returns a vector of row maps with keyword column names. Result values
use longs, doubles, strings, byte arrays, and nil for the corresponding
SQLite storage classes.




## <a name="babashka.sqlite/close!">`close!`</a>
``` clojure
(close! conn)
```
Function.

Closes conn and releases its prepared statements and registered functions.
Returns nil.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L258-L272">Source</a></sub></p>

## <a name="babashka.sqlite/create-aggregate!">`create-aggregate!`</a>
``` clojure
(create-aggregate! conn name spec)
(create-aggregate! conn name nargs spec)
```
Function.

Registers a reduce-style aggregate on conn. SQL calls the aggregate by name.
Returns conn.

    (create-aggregate! conn "product"
      {:init 1
       :step (fn [acc v] (* acc v))})

:init is the initial accumulator value. :step receives the accumulator and
the values from one row. It returns the next accumulator. :finish converts
the final accumulator to the SQL result. Its default is identity.

For zero rows, the :finish function receives the :init value. Pass the
required argument count before spec. If you omit the count, the aggregate
accepts any number of arguments. :deterministic has the same meaning as in
create-function!.

The aggregate keeps separate state for each group. An exception from :step
or :finish becomes a SQL error.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L465-L527">Source</a></sub></p>

## <a name="babashka.sqlite/create-function!">`create-function!`</a>
``` clojure
(create-function! conn name f)
(create-function! conn name f opts)
(create-function! conn name nargs f)
(create-function! conn name nargs f opts)
```
Function.

Registers f on conn as a SQL function. SQL calls the function by name.
Returns conn.

f receives longs, doubles, strings, byte arrays, and nil. It can return these
values or a boolean. An exception from f becomes a SQL error.

Pass nargs before f to require a fixed argument count. If you omit nargs,
the function accepts any number of arguments.

opts is a map of options, or nil if absent.
:deterministic declares that f always returns the same result for the same
arguments. SQLite can then cache or optimize calls.

The registration lasts until close! closes conn.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L430-L463">Source</a></sub></p>

## <a name="babashka.sqlite/execute!">`execute!`</a>
``` clojure
(execute! db q)
```
Function.

Runs a statement and returns {:rows-changed n :last-insert-rowid id}.

:rows-changed is the number of rows that the statement changed.
:last-insert-rowid is the row ID from the most recent insert on the
connection. db and q accept the same values as query.
Throws the same ex-info as query.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L549-L557">Source</a></sub></p>

## <a name="babashka.sqlite/interrupt!">`interrupt!`</a>
``` clojure
(interrupt! conn)
```
Function.

Interrupts the running query on conn. Call this function from another
thread.
The interrupted query throws an ex-info with :code 9.
Returns nil.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L578-L587">Source</a></sub></p>

## <a name="babashka.sqlite/open">`open`</a>
``` clojure
(open path)
(open path opts)
```
Function.

Opens a connection to the database file at path, or to a new in-memory
database if path is nil.
Creates the file if it does not exist.
Returns a connection for query, execute!, create-function!,
create-aggregate!, interrupt! and close!.

Use the connection from one thread at a time.
The connection waits up to five seconds for a lock.
It reuses the prepared statements of up to 128 SQL strings.

opts is a map of options, or nil if absent.
:read-only opens an existing database without write access.
:flags sets raw SQLITE_OPEN_* flags instead of :read-only.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L221-L256">Source</a></sub></p>

## <a name="babashka.sqlite/query">`query`</a>
``` clojure
(query db q)
```
Function.

Runs a query and returns a vector of maps. Each map is one result row.
Column names are keywords. SQL NULL values become nil.

db can be a connection from open, a database file path, or nil. q can be a
SQL string or a vector. The vector starts with SQL. Each ? in SQL uses the
next value in the vector. A file path or nil opens and closes a connection
for this call.

Throws an ex-info if SQLite reports an error.
Its data holds the extended result code in :code and its name in
:code-name.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L534-L547">Source</a></sub></p>

## <a name="babashka.sqlite/version">`version`</a>
``` clojure
(version)
```
Function.

Returns the SQLite library version.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L209-L211">Source</a></sub></p>

## <a name="babashka.sqlite/with-conn">`with-conn`</a>
``` clojure
(with-conn [sym path] & body)
(with-conn [sym path opts] & body)
```
Macro.

Opens a connection to path for body and closes it after body finishes.
Returns the result of body.
path is a database file path, or nil for an in-memory database.
opts is passed to open.

    (with-conn [db "app.db" {:read-only true}]
      (query db "select * from users"))
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L274-L289">Source</a></sub></p>

## <a name="babashka.sqlite/with-transaction">`with-transaction`</a>
``` clojure
(with-transaction conn & body)
```
Macro.

Evaluates body in an immediate transaction on conn.
Commits if body returns, and returns its result.
Rolls back if body throws.

An immediate transaction takes the write lock before body starts. The
transaction owns conn until body finishes. All statements in body must use
conn.
<p><sub><a href="https://github.com/babashka/babashka.sqlite/blob/main/src/babashka/sqlite.clj#L559-L576">Source</a></sub></p>
