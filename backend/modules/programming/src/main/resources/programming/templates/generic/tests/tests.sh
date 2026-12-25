# Replace this script and the image to support a language. It has to write JUnit XML.
output=$(sh assignment/program.sh)

# From here on nothing of the student runs, so nobody but this script writes results. Keep this order.
kill -9 -1
rm -rf results && mkdir results || exit 200

if [ "$output" = "Hello, world" ]; then
  result=""
else
  result='<failure message="Expected: Hello, world"/>'
fi
echo "<testsuite name=\"tests\"><testcase name=\"greets the world\">$result</testcase></testsuite>" > results/tests.xml
