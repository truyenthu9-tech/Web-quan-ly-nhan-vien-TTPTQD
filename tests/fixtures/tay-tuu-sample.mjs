import { writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { spreadsheet } from './office.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));

export const SAMPLE_EMPLOYEES = [
    { username: 'nv_tuan_gl', fullName: 'Nguyễn Minh Tuấn', email: 'tuan.nm.gl@ptqd.local', phone: '0901000101', password: 'Tuan@2026', projectIndex: 0 },
    { username: 'nv_ha_gl', fullName: 'Phạm Thu Hà', email: 'ha.pt.gl@ptqd.local', phone: '0901000102', password: 'HaPt@2026', projectIndex: 1 },
    { username: 'nv_nam_gl', fullName: 'Lê Hoàng Nam', email: 'nam.lh.gl@ptqd.local', phone: '0901000103', password: 'NamLh@2026', projectIndex: 2 },
    { username: 'nv_thao_gl', fullName: 'Vũ Phương Thảo', email: 'thao.vp.gl@ptqd.local', phone: '0901000104', password: 'Thao@2026', projectIndex: null },
    { username: 'nv_duc_gl', fullName: 'Trần Anh Đức', email: 'duc.ta.gl@ptqd.local', phone: '0901000105', password: 'DucTa@2026', projectIndex: null },
];

export const SAMPLE_PROJECTS = [
    {
        file: 'tay-tuu-du-an-1-cong-vien-cong-nghe-so.xlsx',
        name: 'Khu Công viên công nghệ số và hỗn hợp (Phú Diễn & Tây Tựu)',
        documentRef: 'TB-GL-2026/01',
        assignee: 'Nguyễn Minh Tuấn',
        rows: [
            ['GL-001', 'Hộ gia đình ông Trần Văn Minh', 'TDP Số 1, Phường Tây Tựu, Hà Nội', 'Nguyễn Minh Tuấn', 'Phường Tây Tựu', '33', '501', '320', 'Đất ở / nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-001'],
            ['GL-002', 'Hộ gia đình bà Lê Thị Hạnh', 'TDP Số 2, Phường Tây Tựu, Hà Nội', 'Nguyễn Minh Tuấn', 'Phường Tây Tựu', '33', '508', '150', 'Đất ở / nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-002 (thửa 1/2, tổng 405 m²)'],
            ['GL-002', 'Hộ gia đình bà Lê Thị Hạnh', 'TDP Số 2, Phường Tây Tựu, Hà Nội', 'Nguyễn Minh Tuấn', 'Phường Tây Tựu', '33', '509', '255', 'Đất ở / nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-002 (thửa 2/2, tổng 405 m²)'],
            ['GL-003', 'Hộ gia đình ông Phạm Đức Long', 'TDP Số 3, Phường Tây Tựu, Hà Nội', 'Nguyễn Minh Tuấn', 'Phường Tây Tựu', '33', '515', '987.5', 'Đất nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-003'],
            ['GL-004', 'Hộ gia đình bà Vũ Thị Mai', 'TDP Số 4, Phường Tây Tựu, Hà Nội', 'Nguyễn Minh Tuấn', 'Phường Tây Tựu', '33', '522', '541', 'Đất ở / nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-004'],
            ['GL-005', 'Hộ gia đình ông Đỗ Văn Khánh', 'TDP Số 5, Phường Tây Tựu, Hà Nội', 'Nguyễn Minh Tuấn', 'Phường Tây Tựu', '33', '529', '124', 'Đất ở (giả lập)', '', 'Thông báo giả lập GL-005'],
        ],
    },
    {
        file: 'tay-tuu-du-an-2-tai-dinh-cu-1-5ha.xlsx',
        name: 'Hạ tầng kỹ thuật khu đất 1,5 ha phục vụ tái định cư',
        documentRef: 'TB-GL-2026/02',
        assignee: 'Phạm Thu Hà',
        rows: [
            ['GL-006', 'Hộ gia đình bà Bùi Thị Lan', 'TDP Số 6, Phường Tây Tựu, Hà Nội', 'Phạm Thu Hà', 'Phường Tây Tựu', '34', '536', '167', 'Đất ở (giả lập)', '', 'Thông báo giả lập GL-006'],
            ['GL-007', 'Hộ gia đình ông Hoàng Văn Dũng', 'TDP Số 7, Phường Tây Tựu, Hà Nội', 'Phạm Thu Hà', 'Phường Tây Tựu', '34', '543', '192', 'Đất ở (giả lập)', '', 'Thông báo giả lập GL-007'],
            ['GL-008', 'Hộ gia đình bà Ngô Thị Thu', 'TDP Số 8, Phường Tây Tựu, Hà Nội', 'Phạm Thu Hà', 'Phường Tây Tựu', '34', '550', '75.6', 'Đất ở (giả lập)', '', 'Thông báo giả lập GL-008'],
            ['GL-009', 'Hộ gia đình ông Đặng Quốc Huy', 'TDP Số 9, Phường Tây Tựu, Hà Nội', 'Phạm Thu Hà', 'Phường Tây Tựu', '34', '557', '1250', 'Đất nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-009'],
            ['GL-010', 'Hộ gia đình bà Phan Thị Hương', 'TDP Số 10, Phường Tây Tựu, Hà Nội', 'Phạm Thu Hà', 'Phường Tây Tựu', '34', '564', '268.4', 'Đất ở / nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-010'],
        ],
    },
    {
        file: 'tay-tuu-du-an-3-vanh-dai-3-5.xlsx',
        name: 'Xây dựng đường Vành đai 3,5 (cầu Thượng Cát – QL32)',
        documentRef: 'TB-GL-2026/03',
        assignee: 'Lê Hoàng Nam',
        rows: [
            ['GL-011', 'Hộ gia đình ông Nguyễn Văn Phúc', 'TDP Số 11, Phường Tây Tựu, Hà Nội', 'Lê Hoàng Nam', 'Phường Tây Tựu', '35', '571', '356', 'Đất ở / nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-011'],
            ['GL-012', 'Hộ gia đình bà Trịnh Thị Hoa', 'TDP Số 12, Phường Tây Tựu, Hà Nội', 'Lê Hoàng Nam', 'Phường Tây Tựu', '35', '578', '482', 'Đất nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-012'],
            ['GL-013', 'Hộ gia đình ông Đinh Văn Thành', 'TDP Số 13, Phường Tây Tựu, Hà Nội', 'Lê Hoàng Nam', 'Phường Tây Tựu', '35', '585', '91.2', 'Đất ở (giả lập)', '', 'Thông báo giả lập GL-013'],
            ['GL-014', 'Hộ gia đình bà Lương Thị Ngọc', 'TDP Số 14, Phường Tây Tựu, Hà Nội', 'Lê Hoàng Nam', 'Phường Tây Tựu', '35', '592', '610', 'Đất nông nghiệp (giả lập)', '', 'Thông báo giả lập GL-014'],
            ['GL-015', 'Hộ gia đình ông Hà Văn Tùng', 'TDP Số 15, Phường Tây Tựu, Hà Nội', 'Lê Hoàng Nam', 'Phường Tây Tựu', '35', '599', '205', 'Đất ở (giả lập)', '', 'Thông báo giả lập GL-015'],
        ],
    },
];

export const PROJECT_HEADERS = [
    'Mã người dân',
    'Họ và tên',
    'Địa chỉ',
    'Nhân viên phụ trách',
    'Địa bàn',
    'Số tờ bản đồ',
    'Số thửa',
    'Diện tích (m²)',
    'Mục đích sử dụng',
    'Hoa màu',
    'Đặc điểm',
];

export function writeSampleSpreadsheets() {
    const written = [];
    for (const project of SAMPLE_PROJECTS) {
        const path = join(HERE, project.file);
        writeFileSync(path, spreadsheet([PROJECT_HEADERS, ...project.rows]));
        written.push(path);
    }
    const combinedPath = join(HERE, 'tay-tuu-tong-hop-gia-lap.xlsx');
    const combinedHeaders = [...PROJECT_HEADERS, 'Dự án thực hiện'];
    const combinedRows = SAMPLE_PROJECTS.flatMap(project => project.rows.map(row => [...row, project.name]));
    writeFileSync(combinedPath, spreadsheet([combinedHeaders, ...combinedRows]));
    written.push(combinedPath);
    return written;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
    for (const file of writeSampleSpreadsheets()) {
        console.log('Generated:', file);
    }
}
