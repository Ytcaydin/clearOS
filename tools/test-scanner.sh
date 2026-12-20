#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
javac -d "$OUT" app/src/main/java/com/clearos/ultra/{SafeScanner,TrashStore,QuarantineManager,ExcludedPaths,SimilarityIndex,RiskEngine,DisplayPaths,PermissionUsage,VaultBackup}.java tools/{ScannerSelfTest,UltraCoreSelfTest,QuarantineRegressionTest,BatchPurgeSelfTest,V5RecoverySelfTest,PermissionUsageSelfTest,VaultBackupSelfTest}.java
java -cp "$OUT" ScannerSelfTest
java -cp "$OUT" UltraCoreSelfTest

java -cp "$OUT" QuarantineRegressionTest
java -cp "$OUT" BatchPurgeSelfTest
java -cp "$OUT" V5RecoverySelfTest
java -cp "$OUT" PermissionUsageSelfTest
java -cp "$OUT" VaultBackupSelfTest

# Parse-only Android Java verification; the Android SDK/API linker runs in CircleCI.
javac -d "$OUT" tools/JavaSyntaxCheck.java
java -cp "$OUT" JavaSyntaxCheck
