#!/usr/bin/env bash
# 두 체크아웃의 소스와 생성 코드는 임시 빌드에서만 결합합니다.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
baseline=${1:?Boot 3.5.16 checkout required}
boot=${2:?Boot version required}
runtime=${3:?Runtime checkout required}
: "${JAVA17_HOME:?JDK 17 required for the reference build}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
reports="$root/target/consumer-$boot"
mkdir -p "$work/old" "$work/new" "$reports"
cp -R "$baseline/pom.xml" "$baseline/src" "$work/old/"
cp -R "$root/pom.xml" "$root/src" "$work/new/"
tests=src/test/java/egovframework/com/consumer
mkdir -p "$work/old/$tests"
cp "$root/$tests/HomepageContractTest.java" "$root/$tests/ReactScreenRequestTest.java" \
    "$root/$tests/SecurityErrorContractTest.java" "$work/old/$tests/"
# 기준판에도 일정 상세 조회 수정(공식 PR #244)을 적용해 JSON 전환의 영향만 비교합니다.
mapper=src/main/resources/egovframework/mapper/let/cop/smt/sim/EgovIndvdlSchdulManage_SQL_hsql.xml
cp "$root/$mapper" "$work/old/$mapper"
handler=org/egovframe/rte/ptl/mvc/bind/exception/EgovRestExceptionHandler.java
for app in old new; do
    rev=c6ce9dfcb976cc794c086f4bc4525b9e2bfe8018
    if [[ $app == new ]]; then rev=81099b6bc74dd16c685fc937f6607b0ba695797d; fi
    dest="$work/$app/src/test/java"
    mkdir -p "$dest/consumer" "$dest/$(dirname "$handler")"
    git -C "$runtime" show "$rev:Presentation/org.egovframe.rte.ptl.mvc/src/main/java/$handler" > "$dest/$handler"
    cp "$root/verification/consumer/RuntimeProblemContractTest.java" "$dest/consumer/"
done
cd "$work"
JAVA_HOME="$JAVA17_HOME" mvn -B -ntp -V -f old -Dtest=HomepageContractTest,ReactScreenRequestTest,SecurityErrorContractTest,RuntimeProblemContractTest -DfailIfNoTests=true test
cp old/target/surefire-reports/TEST-*HomepageContractTest.xml "$reports/baseline.xml"
cp old/target/surefire-reports/TEST-*ReactScreenRequestTest.xml "$reports/baseline-react.xml"
cp old/target/surefire-reports/TEST-*RuntimeProblemContractTest.xml "$reports/baseline-runtime.xml"
cp old/target/surefire-reports/TEST-*SecurityErrorContractTest.xml "$reports/baseline-security.xml"
# 기존 문서의 공개 GET 두 개와 이들이 참조하는 스키마로 소비자를 생성합니다.
jq '{openapi,info,paths:(.paths|with_entries(select(.key=="/mainPage" or .key=="/board/{bbsId}/{nttId}"))|map_values({get})),components}' \
    old/target/consumer/api.json > public.json
version=7.29.0
mvn -B -ntp org.apache.maven.plugins:maven-dependency-plugin:3.9.0:copy \
    -Dartifact=org.openapitools:openapi-generator-cli:$version -DoutputDirectory="$work"
"$JAVA_HOME/bin/java" -jar "openapi-generator-cli-$version.jar" generate -g java --library restclient \
    -i public.json -o generated --openapi-normalizer REMOVE_UNUSED_COMPONENTS=true \
    --additional-properties=useSpringBoot4=true,useJackson3=true,useJakartaEe=true,openApiNullable=false,hideGenerationTimestamp=true
cp -R generated/src/main/java/. new/src/test/java/
cp "$root/verification/consumer/GeneratedConsumerTest.java" "new/$tests/"
mvn -B -ntp -V -f new -Dspring-boot.version="$boot" -Dtest=HomepageContractTest,ReactScreenRequestTest,SecurityErrorContractTest,GeneratedConsumerTest,RuntimeProblemContractTest -DfailIfNoTests=true verify
cp new/target/surefire-reports/TEST-*ConsumerTest.xml new/target/surefire-reports/TEST-*ContractTest.xml \
    new/target/surefire-reports/TEST-*ReactScreenRequestTest.xml "$reports/"
# 서버 주소와 임시 포트만 제외합니다. 예제나 필드 누락도 차이로 처리합니다.
for app in old new; do
    jq -S 'del(.servers)' "$app/target/consumer/api.json" > "$app.json"
done
cmp old.json new.json
jq '{paths:(.paths|length),operations:([.paths[]|keys[]]|length),schemas:(.components.schemas|length)}' new.json
python3 - "$reports" <<'PY'
import pathlib, sys, xml.etree.ElementTree as ET
for name, count in [('baseline', 5), ('baseline-runtime', 2), ('baseline-react', 7), ('baseline-security', 3), ('TEST-consumer.RuntimeProblemContractTest', 2),
                    ('TEST-egovframework.com.consumer.HomepageContractTest', 5),
                    ('TEST-egovframework.com.consumer.ReactScreenRequestTest', 7),
                    ('TEST-egovframework.com.consumer.SecurityErrorContractTest', 3),
                    ('TEST-egovframework.com.consumer.GeneratedConsumerTest', 2)]:
    suite = ET.parse(pathlib.Path(sys.argv[1]) / (name + '.xml')).getroot()
    totals = [int(suite.attrib[k]) for k in ('tests', 'failures', 'errors', 'skipped')]
    if totals != [count, 0, 0, 0]:
        raise SystemExit(f'{name}: {totals}')
    for node in suite.findall('properties/property'):
        if node.get('name') not in ('java.version', 'java.vendor', 'spring-boot.version'):
            suite.find('properties').remove(node)
    for node in suite.iter():
        for log in node.findall('system-out') + node.findall('system-err'):
            node.remove(log)
    ET.ElementTree(suite).write(pathlib.Path(sys.argv[1]) / (name + '.xml'), encoding='utf-8')
PY
