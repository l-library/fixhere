import type { ReactNode } from 'react';
import { Route, Routes } from 'react-router-dom';
import { reports } from './api';
import { Load } from './shared';
import { ReportHeader } from './ReportHeader';
import { MyReport, ReportList, SummaryDetail } from './ReportRecords';
import ReportForm from './ReportForm';
import './report.css';

export default function ReportPage({ headerExtra }: { headerExtra?: ReactNode }) {
  return (
    <>
      <ReportHeader extra={headerExtra} />
      <main className="report-main">
        <Routes>
          <Route index element={
            <>
              <div className="page-heading">
                <h1>校园设施报修</h1>
                <p>填写故障地点和现场情况，方便维修人员快速定位。</p>
              </div>
              <Load load={reports.options}>{data => <ReportForm options={data} />}</Load>
            </>
          } />
          <Route path="mine" element={<ReportList view="mine" />} />
          <Route path="mine/:id" element={<MyReport />} />
          <Route path="following" element={<ReportList view="following" />} />
          <Route path="summaries" element={<ReportList view="summaries" />} />
          <Route path="summaries/:id" element={<SummaryDetail />} />
          <Route path="*" element={<h1>页面不存在</h1>} />
        </Routes>
      </main>
    </>
  );
}
