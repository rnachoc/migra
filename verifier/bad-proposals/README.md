# Tests that must not get in

`verifier/characterize-test.sh` adds these classes to the proposed tests of the synthetic application. Each one is wrong in a way that a model could be wrong, and the filters have to reject it for the reason that its comment gives. The script puts them in a package of the application first.
