# Replace this script and the image to support a language. It has to write JUnit XML.
output=$(sh assignment/program.sh)
status=$?

# From here on nothing of the student runs, so nobody but this script writes results. Keep this order.
kill -9 -1
rm -rf results || exit 200 # somebody protects files with results; the build fails
mkdir results || exit 1

# check <name> <expected> <actual>
check() {
  if [ "$2" = "$3" ]; then echo "<testcase name=\"$1\"/>"; else echo "<testcase name=\"$1\"><failure message=\"Expected: $2\"/></testcase>"; fi
}

{
  echo '<testsuite name="tests">'
  check "greets the world" "Hello, world" "$output"
  # from /input, which the student's code cannot change
  if [ -f /input/work/hidden/tests.sh ]; then . /input/work/hidden/tests.sh; fi
  echo '</testsuite>'
} > results/tests.xml
