import { crc32 } from 'node:zlib';

const escape = value => String(value).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');
const packageNs = 'http://schemas.openxmlformats.org/package/2006';
const officeRel = 'http://schemas.openxmlformats.org/officeDocument/2006/relationships';
const xlsxNs = 'http://schemas.openxmlformats.org/spreadsheetml/2006/main';
const wordNs = 'http://schemas.openxmlformats.org/wordprocessingml/2006/main';

function archive(parts) {
    const locals = [], directory = [];
    let offset = 0;
    for (const [key, value] of Object.entries(parts)) {
        const name = Buffer.from(key);
        const data = Buffer.from('<?xml version="1.0" encoding="UTF-8"?>' + value);
        const local = Buffer.alloc(30);
        local.writeUInt32LE(0x04034b50);
        local.writeUInt16LE(20, 4);
        local.writeUInt32LE(crc32(data), 14);
        local.writeUInt32LE(data.length, 18);
        local.writeUInt32LE(data.length, 22);
        local.writeUInt16LE(name.length, 26);
        const central = Buffer.alloc(46);
        central.writeUInt32LE(0x02014b50);
        central.writeUInt16LE(20, 4);
        central.writeUInt16LE(20, 6);
        central.writeUInt32LE(crc32(data), 16);
        central.writeUInt32LE(data.length, 20);
        central.writeUInt32LE(data.length, 24);
        central.writeUInt16LE(name.length, 28);
        central.writeUInt32LE(offset, 42);
        locals.push(local, name, data);
        directory.push(central, name);
        offset += local.length + name.length + data.length;
    }
    const end = Buffer.alloc(22);
    end.writeUInt32LE(0x06054b50);
    end.writeUInt16LE(directory.length / 2, 8);
    end.writeUInt16LE(directory.length / 2, 10);
    end.writeUInt32LE(directory.reduce((total, size) => total + size.length, 0), 12);
    end.writeUInt32LE(offset, 16);
    return Buffer.concat([...locals, ...directory, end]);
}

const relations = (type, target) => `<Relationships xmlns="${packageNs}/relationships"><Relationship Id="rId1" Type="${officeRel}/${type}" Target="${target}"/></Relationships>`;
const types = overrides => `<Types xmlns="${packageNs}/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>${overrides.map(([part, mime]) => `<Override PartName="/${part}" ContentType="${mime}"/>`).join('')}</Types>`;

export function spreadsheet(rows) {
    const content = rows.map((cells, index) => `<row r="${index + 1}">${cells.map((value, column) => `<c r="${String.fromCharCode(65 + column)}${index + 1}" t="inlineStr"><is><t>${escape(value)}</t></is></c>`).join('')}</row>`).join('');
    return archive({
        '[Content_Types].xml': types([
            ['xl/workbook.xml', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml'],
            ['xl/worksheets/sheet1.xml', 'application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml']
        ]),
        '_rels/.rels': relations('officeDocument', 'xl/workbook.xml'),
        'xl/workbook.xml': `<workbook xmlns="${xlsxNs}" xmlns:r="${officeRel}"><sheets><sheet name="DuLieu" sheetId="1" r:id="rId1"/></sheets></workbook>`,
        'xl/_rels/workbook.xml.rels': relations('worksheet', 'worksheets/sheet1.xml'),
        'xl/worksheets/sheet1.xml': `<worksheet xmlns="${xlsxNs}"><sheetData>${content}</sheetData></worksheet>`
    });
}

export function document(rows) {
    const content = rows.map(cells => '<w:tr>' + cells.map(value =>
        `<w:tc><w:p><w:r><w:t>${escape(value)}</w:t></w:r></w:p></w:tc>`).join('') + '</w:tr>').join('');
    return archive({
        '[Content_Types].xml': types([['word/document.xml', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml']]),
        '_rels/.rels': relations('officeDocument', 'word/document.xml'),
        'word/document.xml': `<w:document xmlns:w="${wordNs}"><w:body><w:tbl>${content}</w:tbl></w:body></w:document>`
    });
}
