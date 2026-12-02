# Mutants for mutsweep.py. M is predefined as "src/main/java/org/dbunit/".
# Each tuple: (id, source path relative to the copy, exact snippet that occurs once, replacement, -Dtest value).
# Pick one-line rules a test should pin: guards, early returns, boundary checks, ordering, labels in messages.
# A survivor is a candidate finding only after a second pass against every test class that names the class
# (or the whole unit suite) still lets it pass.
MUTANTS = [
    ("M01", M + "annotation/runtime/TestCaseRestoration.java",
     "for (int i = undoSteps.size() - 1; i >= 0; i--)",
     "for (int i = 0; i < undoSteps.size(); i++)",
     "TestCaseRestorationTest,TestCaseConfigurerTest"),
    ("M02", M + "dataset/yaml/YamlWriter.java",
     "final boolean hasNoFraction = decimal.scale() == 0;",
     "final boolean hasNoFraction = false;",
     "YmlWriterTest,YmlDataSetTest"),
]
