import React, { useState } from 'react';
import { params } from '../api/client.js';
import { Badge, Box, List, SearchField, Table, Title, dateOnly, useDebounced, useEmployeeNames } from '../components/ui.jsx';

const areaFormat = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');

export default function CompulsoryRecovery({ user }) {
  const director = user?.role === 'DIRECTOR';
  const [search, setSearch] = useState('');
  const term = useDebounced(search);
  const names = useEmployeeNames(director);

  const head = director
    ? ['Người dân', 'Dự án', 'Nhân viên phụ trách', 'Thửa / Diện tích', 'Bước từ chối', 'Lý do từ chối', 'Ngày chuyển']
    : ['Người dân', 'Dự án', 'Thửa / Diện tích', 'Bước từ chối', 'Lý do từ chối', 'Ngày chuyển'];

  return <>
    <Title title="Thu hồi đất"
      description={director
        ? 'Danh sách các hộ dân thuộc diện cưỡng chế thu hồi đất trên toàn bộ dự án.'
        : 'Danh sách các hộ dân thuộc diện cưỡng chế thu hồi đất trong phạm vi bạn phụ trách.'} />
    <div className="page-stack">
      <Box title="Danh sách cưỡng chế thu hồi đất" icon="alert"
        actions={<SearchField label="Tìm theo người dân, mã hồ sơ hoặc dự án" value={search} onChange={setSearch} />}>
        <List path={'/projects/compulsory-recoveries' + params({ search: term })}
          empty={term ? 'Không tìm thấy hồ sơ cưỡng chế thu hồi đất phù hợp.' : 'Chưa có hộ dân nào thuộc diện cưỡng chế thu hồi đất.'}>
          {items => <Table label="Danh sách cưỡng chế thu hồi đất" head={head} rows={items.map(row => {
            const parcelText = [
              row.parcels,
              row.totalAreaM2 != null ? areaFormat.format(row.totalAreaM2) + ' m²' : null,
            ].filter(Boolean).join(' · ') || (row.parcelCount ? row.parcelCount + ' thửa' : 'Chưa xác định');
            return [
              row.projectCitizenId,
              <div className="row-title"><strong>{row.fullName}</strong><small>{row.identityKey}</small></div>,
              <div className="row-title"><strong>{row.projectName}</strong>{row.projectCode && <small>Mã dự án: {row.projectCode}</small>}</div>,
              ...(director ? [names[row.employeeId] || row.employeeId] : []),
              parcelText,
              <Badge tone="danger">{stepLabel(row.stepNo)}</Badge>,
              row.reason || '—',
              dateOnly(row.rejectedAt),
            ];
          })} />}
        </List>
      </Box>
    </div>
  </>;
}
