import { Modal } from 'antd';

export default function ReportGuide({ open, onClose }: { open: boolean; onClose: () => void }) {
  return (
    <Modal title="报修指南" open={open} onCancel={onClose} footer={null} centered>
      <dl className="report-guide">
        <dt>哪些问题可以报修？</dt>
        <dd>仅受理校园公共区域的非紧急设施故障。遇到漏电、火情等危险情况，请先远离现场并联系学校应急渠道。</dd>
        <dt>怎样让维修人员更快找到现场？</dt>
        <dd>选好区域，写清楼层、房间号或附近标志，再描述设备和故障现象。比如“图书馆二楼东区靠窗的第二盏灯一直闪”。</dd>
        <dt>谁可以看到现场图片？</dt>
        <dd>报修和补充说明都可以附图。只有能查看完整工单的人可以从工单下载，单独关注不能查看。请避开人脸、证件和联系方式。</dd>
        <dt>一定要使用 AI 吗？</dt>
        <dd>可以直接填写并提交。需要帮助时，先选择区域、填写描述，再生成草稿。核对后点击“采用草稿”，原始描述会保留。正式描述默认使用原文，也可以单独编辑。</dd>
        <dt>怎样跟进维修进度？</dt>
        <dd>在“我的工单”中查看进度、补充说明。在“浏览工单”里查看公开摘要，关注同一故障后可在“我的关注”中查看进度。</dd>
      </dl>
    </Modal>
  );
}
