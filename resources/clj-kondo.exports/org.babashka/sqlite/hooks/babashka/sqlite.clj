(ns hooks.babashka.sqlite)

(defmacro with-conn [[sym path opts] & body]
  `(let [~sym (babashka.sqlite/open ~path ~opts)]
     ~@body))
