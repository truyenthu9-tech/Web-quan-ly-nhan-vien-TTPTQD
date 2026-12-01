import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { SAMPLE_EMPLOYEES, SAMPLE_PROJECTS, writeSampleSpreadsheets } from './tay-tuu-sample.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));
const ROOT = join(HERE, '../..');
const BASE = (process.env.PTQD_BASE_URL || 'http://127.0.0.1:8080') + '/api/v1';

function loadConfig() {
    try {
        return JSON.parse(readFileSync(join(ROOT, 'work/local/settings.json'), 'utf8'));
    } catch {
        return {};
    }
}

async function api(path, { method = 'GET', auth, body, file, name, key, expected = [200, 201, 202, 204] } = {}) {
    const headers = {};
    if (auth?.accessToken) headers.Authorization = 'Bearer ' + auth.accessToken;
    if (key) headers['Idempotency-Key'] = key;
    let payload = body;
    if (file) {
        const form = new FormData();
        form.set('file', new Blob([file]), name);
        payload = form;
    } else if (body !== undefined) {
        headers['Content-Type'] = 'application/json';
        payload = JSON.stringify(body);
    }
    const res = await fetch(BASE + path, { method, headers, body: payload });
    const text = await res.text();
    const data = text ? JSON.parse(text) : null;
    const allowed = Array.isArray(expected) ? expected : [expected];
    if (!allowed.includes(res.status)) {
        throw new Error(`${method} ${path} -> HTTP ${res.status}: ${text}`);
    }
    return { status: res.status, data };
}

async function pollImport(auth, batchId) {
    for (let i = 0; i < 40; i++) {
        const { data } = await api('/imports/' + batchId, { auth, expected: 200 });
        if (['REVIEW', 'CONFIRMED', 'FAILED'].includes(data.status)) return data;
        await new Promise(resolve => setTimeout(resolve, 350));
    }
    throw new Error('Import polling timed out for batch ' + batchId);
}

async function main() {
    writeSampleSpreadsheets();
    const cfg = loadConfig();
    const dirUser = process.env.BOOTSTRAP_DIRECTOR_USERNAME || cfg.BOOTSTRAP_DIRECTOR_USERNAME;
    const dirPass = process.env.BOOTSTRAP_DIRECTOR_PASSWORD || cfg.BOOTSTRAP_DIRECTOR_PASSWORD;
    const samplePassOverride = process.env.SAMPLE_EMPLOYEE_PASSWORD;
    if (!dirUser || !dirPass) {
        throw new Error('Missing BOOTSTRAP_DIRECTOR_USERNAME / BOOTSTRAP_DIRECTOR_PASSWORD');
    }

    const { data: director } = await api('/auth/login', {
        method: 'POST',
        body: { username: dirUser, password: dirPass },
        expected: 200,
    });

    const employeeGrants = [];
    for (const emp of SAMPLE_EMPLOYEES) {
        const empPass = samplePassOverride || emp.password;
        await api('/accounts', {
            method: 'POST',
            auth: director,
            body: {
                username: emp.username,
                fullName: emp.fullName,
                email: emp.email,
                phone: emp.phone,
                role: 'EMPLOYEE',
                initialPassword: empPass,
            },
            expected: [201, 409],
        });
        const { data: grant } = await api('/auth/login', {
            method: 'POST',
            body: { username: emp.username, password: empPass },
            expected: 200,
        });
        employeeGrants.push(grant);
    }

    const now = Date.now();
    const steps = Array.from({ length: 12 }, (_, index) => ({
        stepNo: index + 1,
        startsAt: new Date(now + (index - 1) * 7 * 86400000).toISOString(),
        endsAt: new Date(now + (index + 1) * 7 * 86400000).toISOString(),
    }));

    for (let i = 0; i < SAMPLE_PROJECTS.length; i++) {
        const sample = SAMPLE_PROJECTS[i];
        const owner = employeeGrants[i];
        const { data: list } = await api('/projects?size=200', { auth: owner, expected: 200 });
        let existing = list.items.find(p => p.name === sample.name);
        let projectId = existing?.id;

        if (!projectId) {
            const { data: created } = await api('/projects', {
                method: 'POST',
                auth: owner,
                key: randomUUID(),
                body: { name: sample.name, documentRef: sample.documentRef },
                expected: [200, 201],
            });
            projectId = created.projectId;
            console.log(`Created project ${projectId} (Mã: ${created.identityKey}): ${sample.name}`);

            const { data: draft } = await api(`/projects/${projectId}/schedule-draft`, {
                method: 'PUT',
                auth: owner,
                body: { steps },
                expected: [200, 201],
            });
            const { data: submitted } = await api(`/schedules/${draft.scheduleId}/submit`, {
                method: 'POST',
                auth: owner,
                body: { version: draft.version },
                expected: 200,
            });
            await api(`/schedules/${draft.scheduleId}/approve`, {
                method: 'POST',
                auth: director,
                body: { version: submitted.version },
                expected: 200,
            });
        } else {
            console.log(`Project already exists (${projectId}): ${sample.name}`);
        }

        const { data: existingImports } = await api(`/projects/${projectId}/imports?size=50`, { auth: owner, expected: 200 });
        if (!existingImports.items.some(b => b.originalName === sample.file && b.status === 'CONFIRMED')) {
            const bytes = readFileSync(join(HERE, sample.file));
            const { data: uploaded } = await api(`/projects/${projectId}/imports`, {
                method: 'POST',
                auth: owner,
                key: randomUUID(),
                file: bytes,
                name: sample.file,
                expected: 202,
            });
            const ready = await pollImport(owner, uploaded.batchId);
            if (ready.status !== 'REVIEW') {
                throw new Error(`Unexpected batch status ${ready.status}: ${ready.error}`);
            }
            const { data: rowsPage } = await api(`/imports/${uploaded.batchId}/rows?size=200`, { auth: owner, expected: 200 });
            const rowIds = rowsPage.items.filter(r => !r.confirmed).map(r => r.rowId);
            if (rowIds.length) {
                await api(`/imports/${uploaded.batchId}/confirm`, {
                    method: 'POST',
                    auth: owner,
                    key: randomUUID(),
                    body: { revision: ready.revision, confirmedRowIds: rowIds },
                    expected: 202,
                });
                const done = await pollImport(owner, uploaded.batchId);
                console.log(`Confirmed ${rowIds.length} rows for ${sample.file} -> ${done.status}`);
            }
        }
    }
    console.log('Sample data seeding completed.');
}

main().catch(err => {
    console.error(err);
    process.exit(1);
});
