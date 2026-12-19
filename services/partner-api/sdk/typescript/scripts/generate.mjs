// Generates src/generated/{v1,v2} from the APPROVED contracts in ../../contract.
// The generated code is never committed: the SDK changes only when a contract change is approved.
//
// Needs Java 11+ and openapi-generator-cli 7.10.0. The jar is looked up in OPENAPI_GENERATOR_JAR,
// then in the local Maven repository (`mvn dependency:get
// -Dartifact=org.openapitools:openapi-generator-cli:7.10.0` puts it there).
import { execFileSync } from 'node:child_process';
import { existsSync, rmSync } from 'node:fs';
import { homedir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const contracts = join(root, '..', '..', 'contract');
const jar = process.env.OPENAPI_GENERATOR_JAR
  ?? join(homedir(), '.m2/repository/org/openapitools/openapi-generator-cli/7.10.0/openapi-generator-cli-7.10.0.jar');
if (!existsSync(jar)) {
  console.error(`openapi-generator-cli not found at ${jar}; set OPENAPI_GENERATOR_JAR`);
  process.exit(1);
}

for (const version of ['v1', 'v2']) {
  const out = join(root, 'src', 'generated', version);
  rmSync(out, { recursive: true, force: true });
  execFileSync('java', ['-jar', jar, 'generate',
    '-i', join(contracts, `public-${version}.json`),
    '-g', 'typescript-fetch',
    '-o', out,
    '--global-property', 'apiTests=false,modelTests=false,apiDocs=false,modelDocs=false',
    '--additional-properties', 'supportsES6=true,hideGenerationTimestamp=true,importFileExtension=.js',
  ], { stdio: ['ignore', 'ignore', 'inherit'] });
  rmSync(join(out, '.openapi-generator'), { recursive: true, force: true });
  rmSync(join(out, '.openapi-generator-ignore'), { force: true });
  console.log(`generated ${version}`);
}
