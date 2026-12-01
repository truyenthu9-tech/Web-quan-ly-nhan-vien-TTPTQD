import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {createHash, randomBytes} from 'node:crypto';
import {constants, copyFile, mkdir, mkdtemp, readFile, rmdir, unlink} from 'node:fs/promises';
import {join, relative, resolve} from 'node:path';
import {createInterface} from 'node:readline';

const bin = process.env.PTQD_PG_BIN || 'C:/Program Files/PostgreSQL/18/bin';
const work = resolve('work');
const settings = resolve(process.env.PTQD_TEST_SETTINGS || 'work/local/settings.json');
const blobs = resolve(process.env.PTQD_TEST_BLOBS || process.env.DRS_FILES || 'work/private-imports');
const cfg = JSON.parse((await readFile(settings, 'utf8')).replace(/^\uFEFF/,''));
const port = Number(cfg.PG_PORT);
assert.ok(Number.isInteger(port) && port >= 1024 && port <= 65535, 'Invalid local PostgreSQL port');
const services = ['auth','project','drs'].map(service => ({
    user: cfg[service.toUpperCase() + '_DB_USER'],
    password: cfg[service.toUpperCase() + '_DB_PASSWORD'],
    database: 'ptqd_' + service
}));
const admin = {user:'ptqd_local',password:cfg.PG_SUPER_PASSWORD};
const base = account => ['-h','127.0.0.1','-p',String(port),'-U',account.user,'-w'];
const quiet = ['-X','-qAt','-v','ON_ERROR_STOP=1'];

function start(executable, account, args) {
    assert.ok(account.user && account.password, 'Missing credentials in local settings');
    return spawn(join(bin, executable + '.exe'), [...base(account), ...args], {
        env:{...process.env, PGPASSWORD:account.password, PGCLIENTENCODING:'UTF8', PGCONNECT_TIMEOUT:'5'},
        windowsHide:true,
        stdio:['pipe','pipe','pipe']
    });
}

function completed(child) {
    return new Promise((resolve,reject)=>{
        child.once('error',reject);
        child.once('close',resolve);
    });
}

async function command(executable, account, args, input, expected = 0) {
    const child = start(executable,account,args);
    const exited=completed(child);
    let out='',err='';
    child.stdout.setEncoding('utf8').on('data',chunk=>{out+=chunk});
    child.stderr.setEncoding('utf8').on('data',chunk=>{err+=chunk});
    child.stdin.on('error',()=>{});
    child.stdin.end(input);
    const actual = await exited;
    assert.equal(actual,expected,executable + ' returned ' + actual + ' for ' + account.user);
    return {out:out.trim(),err};
}

async function withSnapshot(account, fn) {
    const child = start('psql',account,[...quiet,'-d',account.database]);
    const exited = completed(child);
    const lines = createInterface({input:child.stdout});
    child.stderr.resume();
    child.stdin.on('error',()=>{});
    child.stdin.write('BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;\nSELECT pg_export_snapshot();\n');
    try {
        const snapshot = await Promise.race([
            lines[Symbol.asyncIterator]().next().then(({value})=>value),
            exited.then(status=>{throw Error('Snapshot connection exited with code ' + status)})
        ]);
        assert.match(snapshot || '',/^[0-9A-F-]+$/i,'PostgreSQL did not export a snapshot');
        return await fn(snapshot);
    } finally {
        child.stdin.end('ROLLBACK;\n\\q\n');
        lines.close();
        await exited;
    }
}

const fingerprints = String.raw`
SELECT format(
    'SELECT %L, count(*), md5(coalesce(string_agg(hash, '''' ORDER BY hash), '''')) FROM (SELECT md5(to_jsonb(r)::text) AS hash FROM %I.%I r) rows',
    tablename,schemaname,tablename
)
FROM pg_tables WHERE schemaname='public' ORDER BY tablename
\gexec
`;

const fileReferences = 'SELECT DISTINCT file_ref,file_hash FROM import_batch ORDER BY file_ref';
async function sha256(path) {
    return createHash('sha256').update(await readFile(path)).digest('hex');
}

async function checkBlobs(folder, references) {
    const restorePath = join(folder,'blobs');
    await mkdir(restorePath,{mode:0o700});
    const copied = [];
    try {
        for (const reference of references.split(/\r?\n/).filter(Boolean)) {
            const [file,expected] = reference.split('|');
            assert.ok(/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(file), 'Invalid DRS file reference');
            assert.ok(/^[0-9a-f]{64}$/i.test(expected), 'Invalid DRS file hash');
            const destination = join(restorePath,file);
            await copyFile(join(blobs,file),destination,constants.COPYFILE_EXCL);
            copied.push(destination);
            assert.ok(await sha256(destination) === expected.toLowerCase(), 'Restored DRS blob failed SHA-256 check');
        }
        assert.ok(copied.length > 0,'No DRS files in the backup snapshot. Run smoke.mjs first');
        console.log('PASS restore blobs ('+copied.length+' files matched to DRS SHA-256)');
    } finally {
        for (const file of copied) await unlink(file);
        await rmdir(restorePath);
    }
}

async function checkSettings(folder) {
    const copy = join(folder,'settings.json');
    try {
        const originalHash = await sha256(settings);
        await copyFile(settings,copy,constants.COPYFILE_EXCL);
        assert.ok(await sha256(copy) === originalHash, 'Restored settings failed SHA-256 check');
        console.log('PASS copy local configuration and keys (matched SHA-256)');
    } finally {
        await unlink(copy).catch(error=>{if(error.code!=='ENOENT')throw error});
    }
}

async function compare(service, folder) {
    const name = 'ptqd_restore_' + service.database.slice(5) + '_' + randomBytes(6).toString('hex');
    const dump = relative(process.cwd(),join(folder, name + '.dump'));
    const control = [...quiet,'-d','postgres'];
    let created = false;
    try {
        const source = await withSnapshot(service, async snapshot => {
            await command('pg_dump',service,['-d',service.database,'-Fc','--snapshot='+snapshot,'-f',dump]);
            const begin = "BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;\nSET TRANSACTION SNAPSHOT '" + snapshot + "';\n";
            const atSnapshot = async sql => (await command('psql',service,[...quiet,'-d',service.database],
                begin + sql + "\nCOMMIT;\n")).out;
            return {
                rows:await atSnapshot(fingerprints),
                files:service.database==='ptqd_drs' ? await atSnapshot(fileReferences+';') : null
            };
        });
        assert.match(source.rows,/^flyway_schema_history\|/m,'Source is missing its migration history');
        await command('psql',admin,[...control,'-c','CREATE DATABASE '+name+' OWNER '+service.user]);
        created = true;
        await command('psql',admin,[...control,'-c','REVOKE ALL ON DATABASE '+name+' FROM PUBLIC']);
        await command('pg_restore',service,['-d',name,'--exit-on-error','--no-owner','--no-privileges',dump]);
        const actual = (await command('psql',service,[...quiet,'-d',name],fingerprints)).out;
        assert.ok(actual===source.rows,'Restored row counts or fingerprints differ for '+service.database);
        console.log('PASS restore '+service.database+' ('+source.rows.split('\n').length+' migrated tables)');
        if (source.files !== null) {
            const restored = await command('psql',service,[...quiet,'-d',name,'-c',fileReferences]);
            assert.ok(restored.out===source.files,'Restored DRS references differ from source');
            await checkBlobs(folder,restored.out);
        }
    } finally {
        try {
            if (created) await command('psql',admin,[...control,'-c','DROP DATABASE '+name]);
        } finally {
            await unlink(dump).catch(error=>{if(error.code!=='ENOENT')throw error});
        }
    }
}

for (const account of services) {
    assert.match(account.user,/^ptqd_(auth|project|drs)$/,'Expected the dedicated local development role');
    assert.equal(account.user,account.database,'Role ownership differs from local settings');
    const mine = await command('psql',account,[...quiet,'-d',account.database,'-c','select current_user, current_database()']);
    assert.equal(mine.out,account.user+'|'+account.database);
    for (const sibling of services.filter(other=>other!==account)) {
        const denial = await command('psql',account,[...quiet,'-d',sibling.database,'-c','select 1'],undefined,2);
        assert.match(denial.err,/permission denied for database/i,'Expected a CONNECT permission denial, not an authentication or transport failure');
    }
    console.log('PASS isolated role '+account.user);
}

const folder = await mkdtemp(join(work,'restore-drill-'));
const began = performance.now();
try {
    for (const account of services) await compare(account, folder);
    await checkSettings(folder);
} finally {
    await rmdir(folder);
}
console.log('PASS local database, blob and configuration copy drill ('+Math.round(performance.now()-began)+' ms)');
