#!/bin/bash
# 离线自测：原有解析/编码 19 项 + v1.1 分部扫描 24 项 + v1.2 同名章节段扫描
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:?请先设置 JAVA_HOME 指向 JDK 17}"
export PATH="$JAVA_HOME/bin:$PATH"
mkdir -p test/classes
javac -encoding UTF-8 -d test/classes \
  src/com/dali/noveldownloader/NovelParser.java \
  src/com/dali/noveldownloader/Fetcher.java \
  src/com/dali/noveldownloader/ScanEngine.java \
  src/com/dali/noveldownloader/Shelf.java \
  src/com/dali/noveldownloader/CoverColors.java \
  src/com/dali/noveldownloader/ButtonColors.java \
  src/com/dali/noveldownloader/ReaderParser.java \
  src/com/dali/noveldownloader/ReaderPaging.java \
  src/com/dali/noveldownloader/QuarkSync.java \
  test/TestParser.java test/TestScan.java test/TestSegments.java \
  test/TestShelfReader.java test/TestReaderPaging.java test/TestQuark.java
java -Dfile.encoding=UTF-8 -cp test/classes TestParser test/samples
java -Dfile.encoding=UTF-8 -cp test/classes TestScan
java -Dfile.encoding=UTF-8 -cp test/classes TestSegments
java -Dfile.encoding=UTF-8 -cp test/classes TestShelfReader
java -Dfile.encoding=UTF-8 -cp test/classes TestReaderPaging
java -Dfile.encoding=UTF-8 -cp test/classes TestQuark
