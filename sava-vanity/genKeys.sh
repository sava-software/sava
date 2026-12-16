#!/usr/bin/env bash

# Disable tracing even when the caller starts this script with bash -x: a password is read
# and tested below, and a trace prints the operands of every test. The launch is traced by the
# script's own 'set -x' further down, after the last line that reads the password.
set +x
set -e

simpleProjectName="sava-vanity"
readonly simpleProjectName
moduleName="software.sava.vanity"
readonly moduleName
mainClass="software.sava.vanity.Entrypoint"

jvmArgs="-server -Xms64M -Xmx128M"
jvmOverridden=

dockerImage=
build=

prefix=
pCaseSensitive=
p1337Numbers=
p1337Letters=

program=
seeds=

suffix=
sCaseSensitive=
s1337Numbers=
s1337Letters=

numThreads=
numKeys=
keyFormat="base64KeyPair"
keyFileFormat="properties"
checkFound=
logDelay=
outDir=
sigVerify=
encrypt=
kdf="argon2id"
kdfMemoryKB=
kdfParallelism=
kdfIterations=
encryptPassword=

screen=0;

for arg in "$@"
do
  if [[ "$arg" =~ ^--.* ]]; then
    key="${arg%%=*}"
    key="${key##*--}"
    val="${arg#*=}"

    # Each flag below takes a value and is refused when it is named without one: taken as
    # written, its value would be its own name.
    case "$key" in
      jvm | jvmArgs | cf | checkFound | ld | logDelay | nt | numThreads | nk | numKeys | kf | keyFormat | o | outDir | p | prefix | s | suffix | program | seeds)
        if [[ "$arg" != *=* ]]; then
          printf "'%s%s=VALUE' requires a value.\n" "--" "$key";
          exit 2;
        fi
        ;;
    esac

    case "$key" in
      jvm | jvmArgs) jvmArgs="$val"; jvmOverridden="true";;
      d | docker | dockerImage)
        if [[ "$arg" != *=* ]]; then
          dockerImage="sava-vanity:local"
        else
          dockerImage="$val"
        fi
        ;;
      b | build)
        if [[ "$arg" != *=* ]]; then
          build="true"
        else
          case "$val" in
            "" | 1 | true) build="true" ;;
            0 | false) build="false" ;;
            *)
              printf "'%sbuild=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
              exit 2;
            ;;
          esac
        fi
        ;;
      screen)
        case "$val" in
          1|*screen) screen=1 ;;
          0) screen=0 ;;
          *)
            printf "'%sscreen=[0|1]' or '%sscreen' not '%s'.\n" "--" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;

      cf | checkFound) checkFound="$val";;
      ld | logDelay) logDelay="$val";;
      nt | numThreads) numThreads="$val";;
      nk | numKeys) numKeys="$val";;
      kf | keyFormat) keyFormat="$val";;
      kff | keyFileFormat)
        case "$val" in
          json | properties) keyFileFormat="$val" ;;
          *)
            printf "'%skeyFileFormat=[json|properties]' not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      o | outDir) outDir="$val";;

      p | prefix) prefix="$val";;
      pc | pCaseSensitive)
        case "$val" in
          1 | true) pCaseSensitive="true" ;;
          0 | false) pCaseSensitive="false" ;;
          *)
            printf "'%spCaseSensitive=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      pn | p1337Numbers)
        case "$val" in
          1 | true) p1337Numbers="true" ;;
          0 | false) p1337Numbers="false" ;;
          *)
            printf "'%sp1337Numbers=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      pl | p1337Letters)
        case "$val" in
          1 | true) p1337Letters="true" ;;
          0 | false) p1337Letters="false" ;;
          *)
            printf "'%sp1337Letters=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;

      program | seeds)
        # The launch line splits values containing spaces into separate arguments.
        if [[ "$val" =~ [[:space:]] ]]; then
          printf "'%s%s' may not contain whitespace.\n" "--" "$key";
          exit 2;
        fi
        if [[ "$key" == "program" ]]; then
          program="$val"
        else
          seeds="$val"
        fi
        # A runtime built before this search existed does not have this class and fails to start,
        # where it would ignore both values and search by the key's own address.
        mainClass="software.sava.vanity.ProgramAddressEntrypoint"
        ;;

      s | suffix) suffix="$val";;
      sc | sCaseSensitive)
        case "$val" in
          1 | true) sCaseSensitive="true" ;;
          0 | false) sCaseSensitive="false" ;;
          *)
            printf "'%ssCaseSensitive=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      sn | s1337Numbers)
        case "$val" in
          1 | true) s1337Numbers="true" ;;
          0 | false) s1337Numbers="false" ;;
          *)
            printf "'%ss1337Numbers=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      sl | s1337Letters)
        case "$val" in
          1 | true) s1337Letters="true" ;;
          0 | false) s1337Letters="false" ;;
          *)
            printf "'%ss1337Letters=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      sv | sigVerify)
        if [[ "$arg" != *=* ]]; then
          sigVerify="true"
        else
          case "$val" in
            "" | 1 | true) sigVerify="true" ;;
            0 | false) sigVerify="false" ;;
            *)
              printf "'%ssigVerify=[0|1]' or [true|false] not '%s'.\n" "--" "$arg";
              exit 2;
            ;;
          esac
        fi
        ;;
      kdf)
        case "$val" in
          pbkdf2 | argon2id) kdf="$val" ;;
          *)
            printf "'%skdf=[pbkdf2|argon2id]' not '%s'.\n" "--" "$arg";
            exit 2;
          ;;
        esac
        ;;
      kmem | kdfMemoryKB)
        if [[ ! "$val" =~ ^[0-9]+$ ]] || [[ "$val" -le 0 ]]; then
          printf "'%skdfMemoryKB=[positive integer]' not '%s'.\n" "--" "$arg";
          exit 2;
        fi
        kdfMemoryKB="$val"
        ;;
      kpar | kdfParallelism)
        if [[ ! "$val" =~ ^[0-9]+$ ]] || [[ "$val" -le 0 ]]; then
          printf "'%skdfParallelism=[positive integer]' not '%s'.\n" "--" "$arg";
          exit 2;
        fi
        kdfParallelism="$val"
        ;;
      kit | kdfIterations)
        if [[ ! "$val" =~ ^[0-9]+$ ]] || [[ "$val" -le 0 ]]; then
          printf "'%skdfIterations=[positive integer]' not '%s'.\n" "--" "$arg";
          exit 2;
        fi
        kdfIterations="$val"
        ;;
      e | encrypt)
        if [[ "$arg" != *=* ]]; then
          encrypt="true"
        else
          case "$val" in
            "" | 1 | true) encrypt="true" ;;
            0 | false) encrypt="false" ;;
            *)
              # the value is not repeated: it may be the password, given to this flag by mistake
              printf "'%sencrypt=[0|1]' or [true|false].\n" "--";
              exit 2;
            ;;
          esac
        fi
        ;;
      pw | password)
        # Securely prompt for the encryption password (with confirmation) instead of
        # relying on the Java Console. The value is never echoed, stored in shell
        # history, placed on the command line, or passed as a JVM system property; it
        # is handed to the Java runtime only via an environment variable.
        # IFS is emptied for each read: a typed password keeps its leading and trailing spaces and
        # tabs, as it does when the runtime reads it from its console or from the environment.
        encrypt="true"
        while true; do
          IFS= read -r -s -p "Enter encryption password: " encryptPassword
          printf "\n"
          IFS= read -r -s -p "Confirm encryption password: " confirmPassword
          printf "\n"
          if [[ -z "$encryptPassword" ]]; then
            printf "Password must not be empty.\n"
            continue
          fi
          if [[ "$encryptPassword" != "$confirmPassword" ]]; then
            printf "Passwords did not match, please try again.\n"
            continue
          fi
          break
        done
        unset confirmPassword
        ;;
      pe | passwordEnv)
        # Read the encryption password from an already-exported environment variable
        # named by "$val". This keeps the secret out of the process arguments and the
        # script, allowing fully non-interactive runs.
        encrypt="true"
        # The value is never printed: it may be the password itself, typed where the name of
        # its variable belongs. Only a variable name is expanded, as in verifyKey.sh.
        if [[ "$arg" != *=* || ! "$val" =~ ^[a-zA-Z_][a-zA-Z0-9_]*$ ]]; then
          printf "'%spasswordEnv=ENV_VAR_NAME' requires the name of an environment variable.\n" "--";
          exit 2;
        fi
        encryptPassword="${!val}"
        if [[ -z "$encryptPassword" ]]; then
          printf "The environment variable named by '%spasswordEnv' is empty or not set.\n" "--";
          exit 2;
        fi
        ;;

      *)
          # the flag is named without its value, which may be a password under a mistyped name
          printf "Unsupported flag '%s%s'.\n" "--" "$key";
          exit 1;
        ;;
    esac
  else
    # the argument is not repeated: it may be a password typed after a flag that takes none
    printf "Unhandled argument, all flags must begin with '%s'.\n" "--";
    exit 1;
  fi
done

if [[ -z "$outDir" ]]; then
  printf "'%soutDir=[path]' is required so the generated keys are saved to disk.\n" "--";
  exit 2;
fi

# Password bytes must have the same meaning when the saved file is verified.
# Docker supplies its own UTF-8 locale; local encryption requires one on the host.
if [[ -z "$dockerImage" && "$encrypt" == "true" ]]; then
  if ! hostCharset="$(locale charmap)"; then
    printf '%s\n' 'Unable to determine the local character encoding; select an installed UTF-8 locale for encrypted-key generation.' >&2
    exit 2
  fi
  if [[ ! "$hostCharset" =~ ^[uU][tT][fF]-?8$ ]]; then
    printf '%s\n' 'Local encrypted-key generation requires a UTF-8 locale; select an installed UTF-8 locale using LANG or LC_ALL.' >&2
    exit 2
  fi
fi

if [[ -n "$encrypt" ]]; then
  jvmArgs="$jvmArgs -D$moduleName.encrypt=$encrypt"
fi

if [[ -n "$kdf" ]]; then
  jvmArgs="$jvmArgs -D$moduleName.kdf=$kdf"
fi

# Argon2id parameters are all-or-nothing: either provide none (use the defaults) or all
# three of memoryKB, parallelism and iterations. For PBKDF2 only iterations applies.
if [[ "$kdf" == "argon2id" ]]; then
  argon2Count=0
  [[ -n "$kdfMemoryKB" ]] && argon2Count=$((argon2Count + 1))
  [[ -n "$kdfParallelism" ]] && argon2Count=$((argon2Count + 1))
  [[ -n "$kdfIterations" ]] && argon2Count=$((argon2Count + 1))
  if [[ "$argon2Count" -ne 0 && "$argon2Count" -ne 3 ]]; then
    printf "Argon2id parameters are all-or-nothing: provide all of %skdfMemoryKB, %skdfParallelism and %skdfIterations, or none.\n" "--" "--" "--";
    exit 2;
  fi
else
  if [[ -n "$kdfMemoryKB" || -n "$kdfParallelism" ]]; then
    printf "'%skdfMemoryKB' and '%skdfParallelism' are only valid with '%skdf=argon2id'.\n" "--" "--" "--";
    exit 2;
  fi
fi

if [[ -n "$kdfMemoryKB" ]]; then
  jvmArgs="$jvmArgs -D$moduleName.kdfMemoryKB=$kdfMemoryKB"
fi
if [[ -n "$kdfParallelism" ]]; then
  jvmArgs="$jvmArgs -D$moduleName.kdfParallelism=$kdfParallelism"
fi
if [[ -n "$kdfIterations" ]]; then
  jvmArgs="$jvmArgs -D$moduleName.kdfIterations=$kdfIterations"
fi

# Argon2id is memory-hard: each concurrent derivation allocates 'memoryKB' of heap (the
# default is 262144 KB == 256 MiB). When a run encrypts with Argon2id we therefore size the JVM
# heap to (memoryKB * numThreads) plus a 128 MiB buffer for the rest of the process, since up to
# 'numThreads' derivations may run at once. The fixed default 64M/128M heap is far too small
# and would otherwise OutOfMemory. A run that does not encrypt derives nothing and keeps the
# default. This is skipped when the user overrides --jvm.
if [[ "$encrypt" == "true" && "$kdf" == "argon2id" && -z "$jvmOverridden" ]]; then
  argon2MemoryKB="${kdfMemoryKB:-262144}"
  if [[ -n "$numThreads" ]]; then
    heapThreads="$numThreads"
  else
    # Mirror the Java default of half the available processors (at least 1).
    # sysctl answers on macOS. Linux has a sysctl that does not know hw.ncpu, so nproc is asked
    # next. A probe that fails must not end the script, as 'set -e' would for a failed assignment.
    cpuCount="$(sysctl -n hw.ncpu 2>/dev/null || nproc 2>/dev/null || true)"
    [[ ! "$cpuCount" =~ ^[0-9]+$ ]] && cpuCount=2
    heapThreads=$((cpuCount / 2))
    [[ "$heapThreads" -lt 1 ]] && heapThreads=1
  fi
  heapMB=$(((argon2MemoryKB * heapThreads) / 1024 + 128))
  # Replace only the default heap tokens, preserving any -D properties already appended.
  jvmArgs="${jvmArgs/-Xms64M -Xmx128M/-Xms${heapMB}M -Xmx${heapMB}M}"
  printf "Sizing JVM heap to %sM for Argon2id (%s KB x %s thread(s) + 128M buffer).\n" "$heapMB" "$argon2MemoryKB" "$heapThreads";
fi

jvmArgs="$jvmArgs -D$moduleName.sigVerify=$sigVerify -D$moduleName.outDir=$outDir -D$moduleName.numThreads=$numThreads -D$moduleName.numKeys=$numKeys -D$moduleName.keyFormat=$keyFormat -D$moduleName.keyFileFormat=$keyFileFormat -D$moduleName.checkFound=$checkFound -D$moduleName.logDelay=$logDelay -D$moduleName.prefix=$prefix -D$moduleName.pCaseSensitive=$pCaseSensitive -D$moduleName.p1337Numbers=$p1337Numbers -D$moduleName.p1337Letters=$p1337Letters -D$moduleName.suffix=$suffix -D$moduleName.sCaseSensitive=$sCaseSensitive -D$moduleName.s1337Numbers=$s1337Numbers -D$moduleName.s1337Letters=$s1337Letters -D$moduleName.program=$program -D$moduleName.seeds=$seeds -m $moduleName/$mainClass"
IFS=' ' read -r -a jvmArgsArray <<< "$jvmArgs"

# Export the encryption password through an environment variable so the Java runtime
# can read it without it ever appearing on the command line or as a JVM system
# property. This assignment is intentionally kept above 'set -x' so the secret is not
# leaked into the xtrace output.
if [[ -n "$encryptPassword" ]]; then
  export SAVA_VANITY_ENCRYPT_PASSWORD="$encryptPassword"
  unset encryptPassword
fi

# Whether a password is exported is decided here, also above 'set -x', and read below only
# as this flag: xtrace prints the expanded operands of every test, so a test of the
# variable itself after 'set -x' would print the password.
passwordExported="${SAVA_VANITY_ENCRYPT_PASSWORD:+true}"
passwordExported="${passwordExported:-false}"

set -x

if [[ -n "$dockerImage" ]]; then
  if [[ "$build" == "true" ]] || ! docker image inspect "$dockerImage" > /dev/null 2>&1; then
    if [[ "$build" == "true" ]]; then
      printf "Building Docker image '%s' as requested by the build flag.\n" "$dockerImage";
    else
      printf "Docker image '%s' not found locally, building it.\n" "$dockerImage";
    fi
    scriptDir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
    repoRoot="$(cd "$scriptDir/.." && pwd)"
    docker build \
      --build-arg "PROJECT=$simpleProjectName" \
      --secret "id=ORG_GRADLE_PROJECT_savaGithubPackagesUsername,env=ORG_GRADLE_PROJECT_savaGithubPackagesUsername" \
      --secret "id=ORG_GRADLE_PROJECT_savaGithubPackagesPassword,env=ORG_GRADLE_PROJECT_savaGithubPackagesPassword" \
      -t "$dockerImage" \
      -f "$scriptDir/Dockerfile" \
      "$repoRoot"
  fi
  dockerArgs=(run --rm)

  # Only allocate an interactive TTY (-it) when encryption is enabled and no password
  # was supplied via this script. In that case the Java runtime must fall back to the
  # interactive Console prompt, which requires an attached terminal. When a password is
  # already provided (or encryption is disabled), the run is fully non-interactive.
  if [[ -n "$encrypt" && "$encrypt" != "false" && "$passwordExported" == "false" ]]; then
    dockerArgs+=(-it)
  fi

  if [[ "$passwordExported" == "true" ]]; then
    # Pass only the variable name; Docker reads its value from this process'
    # environment, keeping the secret off the command line.
    dockerArgs+=(-e SAVA_VANITY_ENCRYPT_PASSWORD)
  fi

  if [[ -n "$outDir" ]]; then
    # Resolve the host directory to an absolute path and ensure it exists so it
    # can be bind-mounted with write permissions into the container.
    hostOutDir="$(cd "$(dirname "$outDir")" 2>/dev/null && pwd)/$(basename "$outDir")"
    mkdir -p "$hostOutDir"
    dockerArgs+=(--mount "type=bind,source=$hostOutDir,target=/sava/$outDir,readonly=false")
  fi

  dockerArgs+=("$dockerImage")

  docker "${dockerArgs[@]}" "${jvmArgsArray[@]}"
else
  javaExe="$(pwd)/$simpleProjectName/build/images/sava-vanity/bin/java"
  readonly javaExe
  # When not using Docker, (re)build the local jlink binary image. It is rebuilt when
  # the build flag is set or when the image has not been built yet.
  if [[ "$build" == "true" ]] || [[ ! -x "$javaExe" ]]; then
    if [[ "$build" == "true" ]]; then
      printf "Rebuilding local binary image as requested by the build flag.\n";
    else
      printf "Local binary image not found, building it.\n";
    fi
    scriptDir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
    repoRoot="$(cd "$scriptDir/.." && pwd)"
    # The build has no use for the password: do not pass this script's export of it to Gradle.
    (unset SAVA_VANITY_ENCRYPT_PASSWORD; cd "$repoRoot" && ./gradlew ":$simpleProjectName:image")
  fi
  if [[ "$screen" == 0 ]]; then
    "$javaExe" "${jvmArgsArray[@]}"
  else
    screen -S "$simpleProjectName" "$javaExe" "${jvmArgsArray[@]}"
  fi
fi
