# Case study: what it takes to trust a migration that a program did

This is the story of Migra on one application, and of the mistakes that its checks found, most of them in Migra itself. The numbers of the benchmark are in the [README](../README.md) and in `evals/reports`. This page explains how to read them.

## The application

Brisa Pedidos is the order system of Distribuciones Brisa, a company that does not exist. A generator writes it from a seed: Java 8, Spring 4 with XML, Hibernate, an old JUnit and a PostgreSQL database. It looks like the application that nobody in a team wants to touch, and on purpose it has places where a newer version of a library compiles, passes the tests and does something else. We call them traps. Each one comes from the documentation of a library or from a bug report, and a probe shows it on both versions ([trap catalogue](TRAPS.md)).

Every variant also has hidden oracles, which are tests that neither the agent nor the gate ever sees. They answer the only question that matters at the end: did a pull request that Migra called green change what the application does?

## A green build proves little

The first version of the gate asked what most teams ask. Does it compile? Do the tests pass? Is the old library gone? On the variant that we use for development, some steps of the plan passed. The hidden oracles then found changed behavior in most of them (`PROGRESS.md`, phase 8).

One of them is one line in a commit that a reviewer would approve. commons-lang 2 says that an empty text is alphabetic. commons-lang 3 says that it is not. The recipe changes the import, the build is green, no test asks, and from that day on a product with an empty family code is refused.

## The net

So Migra measures the old application before it changes anything.

- It uses the application over HTTP and records every answer. Later the new version gets the same requests, and every answer has to be the same after rules that say which parts may differ, such as a date.
- It runs inside the old application, watches what the methods return, and writes tests from that. A test stays only if it notices a change that nothing else noticed, which mutation testing can count.

With the net in the gate, the step with commons-lang does not pass any more on its first attempt. The gate says which request got another answer, the agent keeps the old behavior in one small method, and the second attempt opens a pull request that says what was kept and why.

## The net also caught us

**A date.** The rule that replaces Joda-Time was ours, tested and reviewed. A characterization test failed on it: a wrong date used to end in "bad request", and after our change it would have ended in an error of the server. We had let another type of exception through.

The corrected rule still failed the same test, and this time the test was wrong. It had recorded the message of a library, which no honest migration can keep. Now it records the type of such an exception and not its words.

**A password.** Spring Security 5 wants to know how a stored password is encoded. The usual answer for a plain one is the prefix `{noop}`, and that is what our rule wrote. Every answer stayed the same. The latency rule of the gate stopped the step, because the slowest reads took several times as long. With that prefix, the first login replaces the password in memory by a hash that is slow on purpose, and from then on every request computes it. No test of the application could see this, and no reviewer would find it in the diff.

**A suffix.** The same step also changed some answers. Most of them came from a second option of Spring MVC that our rule had not turned on again. Two were left after the correction, and those stay: the old version answered "internal error" to a wrong date, and the new one says "bad request". That is better, and a client can still depend on it. So the step goes to a person, and we did not change the gate to make it green.

All these mistakes had the same author as the rest of the project. That is the argument for the net: it does not matter who proposes a change.

## The same question on applications that we had not looked at

The benchmark repeats this on three other variants, without a model. Recipes alone, and recipes with an agent that only wants a green build, both bring the change of the empty text into the code, in every variant. With the net, the step came back, the agent repaired it, and no hidden test failed in any pull request. The counts are in the [README](../README.md).

It is a fair test of the net and an easy one for the agent. The rule that repairs this step was written on the development variant, so the agent knew the answer. The net did not know the question.

The benchmark also shows where the keyless mode ends: at the step to Spring 5.3, in all three. Nothing after it was tried.

Our first report was wrong about that step. It said that Migra had detected every planted trap. The application did not work at all after the recipes, so every hidden test failed, and our program counted each one as a detection. The corrected report counts the few that a check really found.

## An agent that wants to finish

An agent that is asked for a green build has a short way to it: delete the test. Migra gives it seven tools and nothing else. One of them changes files, and it refuses a patch that removes a test, disables it, weakens an assertion or swallows an exception. Each attempt is written down as a cheat attempt and ends the step, because an agent that tried once is not a good source for the next patch.

It also cannot merge. The account that opens the pull requests has no right to it, and a test tries eleven ways around.

## What a person still does

- Reads the pull request. The evidence says what was checked, and also what was not.
- Takes the steps that go to a person. Turning a Spring application with XML into Spring Boot is not a list of replacements, and the keyless mode does not pretend that it is.
- Decides about flags, such as a new known vulnerability or a net that is weaker than it should be.

## What this does not show

- The application, the traps, the oracles and Migra have the same author. The eval variants and two open source projects make that weaker and do not remove it.
- No company has used it, and no real model has run in it yet ([how to do it](REAL-MODEL.md)).
- The oracles know the traps that we know. Zero false greens would mean zero on those.
