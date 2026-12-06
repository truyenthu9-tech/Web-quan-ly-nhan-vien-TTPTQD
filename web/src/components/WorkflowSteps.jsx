import React from 'react';
import { Badge, Meter } from './ui.jsx';

const stepNames = {
  1: 'Tiếp nhận hồ sơ, xây dựng kế hoạch, ban hành kế hoạch',
  2: 'Triển khai cơ chế bồi thường hỗ trợ',
  3: 'Xác lập hồ sơ giải phóng mặt bằng',
  4: 'Lập dự thảo phương án',
  5: 'Công khai dự thảo phương án tại trụ sở UBND xã và nhà văn hoá thôn',
  6: 'Họp kết thúc công khai dự thảo phương án',
  7: 'Sau khi dân đồng ý Trình phê duyệt phương án',
  8: 'UBND xã phê duyệt',
  9: 'Mời công dân đến UBND xã nhận tiền đền bù',
  10: 'Đề nghị ban hành quyết định thu hồi đất',
  11: 'Bàn giao quyết định cho người có đất cần thu hồi',
  12: 'Bàn giao mặt bằng cho chủ đầu tư',
};

export const stepLabel = number => 'Bước ' + String(number).padStart(2, '0');
export const stepHeading = number => stepNames[number] ? `Bước ${number} : ${stepNames[number]}` : `Bước ${number}`;

const tones = { GREEN: 'success', RED: 'danger' };

export default function WorkflowSteps({ steps, selectedStep, onOpen, renderSchedule }) {
  return <div className="step-list">{steps.map(item => (
    <button type="button" className="step-row" key={item.stepNo} disabled={!item.accessible}
      aria-pressed={selectedStep === undefined ? undefined : selectedStep === item.stepNo}
      onClick={() => onOpen(item.stepNo)}>
      <span className="step-main">
        <strong className="step-number">{stepHeading(item.stepNo)}</strong>
        {renderSchedule(item)}
      </span>
      <Badge tone={tones[item.color] ?? (item.overdue ? 'warning' : 'neutral')}>
        {item.color === 'GREEN' ? 'Hoàn thành' : item.overdue ? 'Quá hạn' : item.accessible ? 'Đã mở' : 'Chưa mở'}
      </Badge>
      <Meter value={item.percent} label={'Tiến độ ' + stepLabel(item.stepNo)} tone={tones[item.color]} />
    </button>
  ))}</div>;
}
