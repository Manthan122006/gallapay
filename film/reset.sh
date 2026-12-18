A="$HOME/Library/Android/sdk/platform-tools/adb -s 127.0.0.1:5555"; P=com.axiom.gaddi.film
$A shell pm clear $P >/dev/null; $A shell am start -n $P/com.axiom.gaddi.MainActivity >/dev/null; sleep 3; python3 rec.py do "tap=demo data" wait=3
