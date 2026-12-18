(ns babashka.sqlite-test
  (:require [babashka.fs :as fs]
            [babashka.sqlite :as sq]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(deftest version-test
  (is (re-find #"^3\." (sq/version))))

(deftest query-test
  (sq/with-conn [db nil]
    (testing "ddl and insert report rows changed"
      (sq/execute! db "create table t (i integer, r real, s text, b blob)")
      (is (= 2
             (:rows-changed
              (sq/execute! db ["insert into t values (?, ?, ?, ?), (?, ?, ?, ?)"
                               1 1.5 "a" (byte-array [1 2 3])
                               2 2.5 nil nil])))))
    (testing "values come back typed per cell, NULL as nil"
      (let [[r1 r2] (sq/query db "select * from t order by i")]
        (is (= [1 1.5 "a"] [(:i r1) (:r r1) (:s r1)]))
        (is (= [1 2 3] (vec (:b r1))))
        (is (= [2 2.5 nil nil] [(:i r2) (:r r2) (:s r2) (:b r2)]))))
    (testing "multibyte text round trip: byte length, not char count"
      (is (= [{:s "héllo wörld ✓"}]
             (sq/query db ["select ? s" "héllo wörld ✓"]))))
    (testing "a string parameter with a NUL character binds all of its bytes"
      (is (= [{:h "6100C3A9"}]
             (sq/query db ["select hex(cast(? as blob)) h" "a\u0000\u00e9"]))))
    (testing "booleans bind as integers"
      (is (= [{:v 1}] (sq/query db ["select ? v" true]))))
    (testing "bad sql throws with the sqlite message"
      (is (thrown-with-msg? Exception #"sqlite3:"
                            (sq/query db "select nope from nothing"))))
    (testing "a failing statement leaves the connection usable"
      (is (thrown-with-msg? Exception #"sqlite3:"
                            (sq/query db ["select nope from nothing where x = ?" 1])))
      (is (= [{:one 1}] (sq/query db "select 1 one"))))))

(deftest create-function-test
  (sq/with-conn [db nil]
    (testing "a Clojure fn is callable from SQL"
      (sq/create-function! db "plus2" 1 #(+ % 2))
      (is (= [{:v 42}] (sq/query db "select plus2(40) v"))))
    (testing "string in, string out, multibyte"
      (sq/create-function! db "shout" 1 #(str (str/upper-case %) "!"))
      (is (= [{:v "HÉLLO!"}] (sq/query db ["select shout(?) v" "héllo"]))))
    (testing "a returned string with a NUL character keeps all of its bytes"
      (sq/create-function! db "nul" 0 (constantly "a\u0000b"))
      (is (= [{:h "610062"}] (sq/query db "select hex(cast(nul() as blob)) h"))))
    (testing "functions apply over rows and nil flows through"
      (sq/execute! db "create table t (s text)")
      (sq/execute! db ["insert into t values (?), (?), (?)" "a" "b" nil])
      (sq/create-function! db "tag" 1 #(some->> % (str "x-")))
      (is (= [{:v "x-a"} {:v "x-b"} {:v nil}]
             (sq/query db "select tag(s) v from t"))))
    (testing "variadic nargs -1"
      (sq/create-function! db "sum_all" -1 (fn [& xs] (reduce + 0 xs)))
      (is (= [{:v 6}] (sq/query db "select sum_all(1, 2, 3) v"))))
    (testing "an exception in the fn becomes a SQL error, connection survives"
      (sq/create-function! db "boom" 0 #(throw (ex-info "kapow" {})))
      (is (thrown-with-msg? Exception #"kapow"
                            (sq/query db "select boom()")))
      (is (= [{:one 1}] (sq/query db "select 1 one"))))
    (testing "deterministic opt registers fine"
      (sq/create-function! db "det" 1 inc {:deterministic true})
      (is (= [{:v 2}] (sq/query db "select det(1) v"))))))

(deftest rowid-and-transaction-test
  (sq/with-conn [db nil]
    (sq/execute! db "create table t (id integer primary key, s text)")
    (testing "execute! reports the generated rowid"
      (is (= 1 (:last-insert-rowid (sq/execute! db ["insert into t (s) values (?)" "a"]))))
      (is (= 2 (:last-insert-rowid (sq/execute! db ["insert into t (s) values (?)" "b"])))))
    (testing "with-transaction commits and returns the body value"
      (is (= :done (sq/with-transaction db
                     (sq/execute! db ["insert into t (s) values (?)" "c"])
                     :done)))
      (is (= [{:n 3}] (sq/query db "select count(*) n from t"))))
    (testing "a throw rolls back everything since begin"
      (is (thrown-with-msg? Exception #"kaboom"
                            (sq/with-transaction db
                              (sq/execute! db ["insert into t (s) values (?)" "d"])
                              (throw (ex-info "kaboom" {})))))
      (is (= [{:n 3}] (sq/query db "select count(*) n from t"))))))

(deftest create-aggregate-test
  (sq/with-conn [db nil]
    (sq/execute! db "create table m (grp text, v integer)")
    (sq/execute! db ["insert into m values (?,?), (?,?), (?,?), (?,?)"
                     "a" 2 "a" 3 "b" 5 "b" 7])
    (testing "reduce-style aggregate over group by"
      (sq/create-aggregate! db "product" {:init 1 :step (fn [acc v] (* acc v))})
      (is (= [{:grp "a" :p 6} {:grp "b" :p 35}]
             (sq/query db "select grp, product(v) p from m group by grp order by grp"))))
    (testing ":finish maps the accumulator, zero rows give (finish init)"
      (sq/create-aggregate! db "cnt2"
                            {:init 0
                             :step (fn [acc _] (inc acc))
                             :finish #(* 2 %)})
      (is (= [{:c 8}] (sq/query db "select cnt2(v) c from m")))
      (is (= [{:c 0}] (sq/query db "select cnt2(v) c from m where v > 100"))))
    (testing "an exception in step becomes a SQL error"
      (sq/create-aggregate! db "bad" {:init 0 :step (fn [_ _] (throw (ex-info "agg-boom" {})))})
      (is (thrown-with-msg? Exception #"agg-boom"
                            (sq/query db "select bad(v) from m"))))))

(deftest nargs-default-test
  (sq/with-conn [db nil]
    (testing "create-function! without nargs is variadic"
      (sq/create-function! db "plus" (fn [& xs] (reduce + 0 xs)))
      (is (= [{:a 3 :b 6}] (sq/query db "select plus(1,2) a, plus(1,2,3) b"))))))

(deftest interrupt-test
  (sq/with-conn [db nil]
    (testing "interrupt! from another thread aborts a running query"
      (let [sql "with recursive c(x) as
                 (select 1 union all select x+1 from c limit 100000000)
                 select count(*) n from c"
            fut (future
                  (try (sq/query db sql)
                       :finished
                       (catch Exception e (ex-data e))))]
        (Thread/sleep 100)
        (sq/interrupt! db)
        (is (= {:sql sql :code 9 :code-name "SQLITE_INTERRUPT"}
               (deref fut 10000 :timeout)))))))

(deftest error-code-test
  (let [code (fn [f]
               (try (f) nil
                    (catch clojure.lang.ExceptionInfo e
                      (select-keys (ex-data e) [:code :code-name]))))]
    (sq/with-conn [db nil]
      (testing "a syntax error has code 1 SQLITE_ERROR"
        (is (= {:code 1 :code-name "SQLITE_ERROR"}
               (code #(sq/query db "select nope from nothing")))))
      (testing "a unique violation has extended code 2067 SQLITE_CONSTRAINT_UNIQUE"
        (sq/execute! db "create table u (k integer unique)")
        (sq/execute! db "insert into u values (1)")
        (is (= {:code 2067 :code-name "SQLITE_CONSTRAINT_UNIQUE"}
               (code #(sq/execute! db "insert into u values (1)"))))))
    (testing "opening a missing file read-only has code 14 SQLITE_CANTOPEN"
      (is (= {:code 14 :code-name "SQLITE_CANTOPEN"}
             (fs/with-temp-dir [dir {}]
               (code #(sq/open (str (fs/path dir "missing.db"))
                               {:read-only true}))))))
    (sq/with-conn [db nil]
      (testing "a STRICT type violation has extended code 3091 SQLITE_CONSTRAINT_DATATYPE"
        (sq/execute! db "create table s (k integer) strict")
        (is (= {:code 3091 :code-name "SQLITE_CONSTRAINT_DATATYPE"}
               (code #(sq/execute! db ["insert into s values (?)" "x"]))))))))

(deftest open-v2-test
  (testing "read-only refuses writes but reads"
    (let [path (str (System/getProperty "java.io.tmpdir")
                    "/babashka-sqlite-ro-" (System/currentTimeMillis) ".db")]
      (sq/execute! path "create table k (v integer)")
      (sq/execute! path "insert into k values (7)")
      (let [db (sq/open path {:read-only true})]
        (try
          (is (= [{:v 7}] (sq/query db "select * from k")))
          (is (thrown-with-msg? Exception #"sqlite3:"
                                (sq/execute! db "insert into k values (8)")))
          (finally (sq/close! db))))
      (testing "with-conn rejects a binding of 1 or 4 elements"
        (is (thrown? Exception (macroexpand '(babashka.sqlite/with-conn [db]))))
        (is (thrown? Exception (macroexpand '(babashka.sqlite/with-conn [a "a.db" b "b.db"])))))
      (testing "with-conn passes {:read-only true} to open"
        (sq/with-conn [db path {:read-only true}]
          (is (= [{:v 7}] (sq/query db "select * from k")))
          (is (thrown-with-msg? Exception #"sqlite3:"
                                (sq/execute! db "insert into k values (8)"))))))))

(deftest path-test
  (testing "a string db opens and closes around the call"
    (let [path (str (System/getProperty "java.io.tmpdir")
                    "/babashka-sqlite-test-" (System/currentTimeMillis) ".db")]
      (sq/execute! path "create table k (answer integer)")
      (sq/execute! path "insert into k values (42)")
      (is (= [{:answer 42}] (sq/query path "select * from k"))))))

(defn- refused-registration
  "Returns a function that registers something this sqlite refuses, or nil
  when it refuses none of them. Which registrations get rejected depends on
  the build: winsqlite3 raises SQLITE_MAX_FUNCTION_ARG, so it accepts an
  argument count that other builds refuse. The 255-byte limit on a function
  name is a constant in sqlite's core, so it holds everywhere."
  []
  (sq/with-conn [probe nil]
    (first (for [f [#(sq/create-function! % (apply str (repeat 300 "x")) 1 identity)
                    #(sq/create-function! % "too_wide" 200 identity)]
                 :when (try (f probe) false (catch Exception _ true))]
             f))))

(deftest failed-registration-test
  (if-let [refuse! (refused-registration)]
    (sq/with-conn [db nil]
      (testing "a registration that sqlite refuses does not keep its callbacks"
        (dotimes [_ 20]
          (is (thrown? Exception (refuse! db))))
        ;; each failure closed its own arena, so nothing accumulated
        (is (zero? (count @(:arenas db)))))
      (testing "a registration that succeeds is still released by close!"
        (sq/create-function! db "ok" 1 inc)
        (is (= 1 (count @(:arenas db))))
        (is (= [{:v 2}] (sq/query db "select ok(1) v")))))
    (println "failed registration skipped: this sqlite refused none of the probes")))

(deftest statement-cache-test
  (sq/with-conn [db nil]
    (sq/execute! db "create table c (k integer unique)")
    (testing "a repeated query binds fresh parameters"
      (sq/execute! db ["insert into c values (?)" 1])
      (sq/execute! db ["insert into c values (?)" 2])
      (is (= [{:k 1} {:k 2}] (sq/query db "select k from c order by k"))))
    (testing "an insert of 3 succeeds after a unique violation on 1"
      (is (thrown? Exception (sq/execute! db ["insert into c values (?)" 1])))
      (is (= 1 (:rows-changed (sq/execute! db ["insert into c values (?)" 3])))))
    (testing "select * returns :v after alter table add column v"
      (sq/execute! db "alter table c add column v text")
      (is (= {:k 1 :v nil} (first (sq/query db "select * from c order by k"))))
      (is (= [:k :v] (keys (first (sq/query db "select * from c order by k"))))))
    (testing "a function in SQL runs the same query on the same connection"
      (sq/create-function! db "inner_count" 0
                           (fn [] (:n (first (sq/query db "select count(*) n from c")))))
      (is (= [{:n 3}] (sq/query db "select count(*) n from c")))
      (is (= [{:v 3}] (sq/query db "select inner_count() v"))))
    (testing "the cache keeps at most 128 statements"
      (dotimes [i 200] (sq/query db (str "select " i)))
      (is (= 128 (count @(:stmts db))))
      (is (= [{:v 199}] (sq/query db "select 199 v"))))
    (testing "200 one-off queries evict the least recently used statement"
      (dotimes [i 200]
        (sq/query db "select 'hot' v")
        (sq/query db (str "select " i " one_off")))
      (is (contains? @(:stmts db) "select 'hot' v"))
      (is (not (contains? @(:stmts db) "select 0 one_off")))
      (is (= 128 (count @(:stmts db)))))))

(deftest statement-cache-lock-test
  (fs/with-temp-dir [dir {}]
    (let [path (str (fs/path dir "lock.db"))]
      (sq/execute! path "create table l (v integer)")
      (sq/with-conn [reader path]
        (sq/with-conn [writer path]
          (testing "a writer commits after a select on another connection"
            (sq/query reader "select * from l")
            (sq/execute! writer "insert into l values (1)")
            (is (= [{:v 1}] (sq/query reader "select * from l")))))))))

(deftest close-test
  (testing "sqlite3_close returns 0 after close! with cached statements"
    (let [rc (atom nil)
          close @#'sq/c-close]
      (with-redefs [sq/c-close (fn [db] (reset! rc (close db)))]
        (let [db (sq/open nil)]
          (sq/query db "select 1")
          (sq/close! db)))
      (is (= 0 @rc)))))

(deftest native-lib-test
  (let [native-lib @#'sq/native-lib
        prop "babashka.sqlite.native-lib"
        old (System/getProperty prop)]
    (try
      (testing "the babashka.sqlite.native-lib property sets the library path"
        (System/setProperty prop "/some/libsqlite3.dylib")
        (is (= "/some/libsqlite3.dylib" (native-lib))))
      (testing "without the property, the library path comes from BABASHKA_SQLITE_NATIVE_LIB"
        (System/clearProperty prop)
        (is (= (System/getenv "BABASHKA_SQLITE_NATIVE_LIB") (native-lib))))
      (finally
        (if old (System/setProperty prop old) (System/clearProperty prop))))))
