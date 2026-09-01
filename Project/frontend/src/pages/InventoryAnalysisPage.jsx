import { useEffect, useState } from 'react';
import { FaArrowRight, FaCircleCheck, FaTriangleExclamation } from 'react-icons/fa6';
import PageHeader from '../components/PageHeader';
import LoadingSpinner from '../components/LoadingSpinner';
import { getProducts } from '../services/productService';
import { analyzeProduct } from '../services/multiAgentService';
import { parseApiError } from '../utils/apiError';

const steps = ['Demand Forecaster', 'Reorder Agent', 'Supplier Coordinator', 'Inventory Auditor'];

export default function InventoryAnalysisPage() {
  const [products, setProducts] = useState([]);
  const [productId, setProductId] = useState('');
  const [analysis, setAnalysis] = useState(null);
  const [loadingProducts, setLoadingProducts] = useState(true);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    getProducts().then(setProducts).catch((err) => setError(parseApiError(err))).finally(() => setLoadingProducts(false));
  }, []);

  const runAnalysis = async (event) => {
    event.preventDefault();
    if (!productId) return;
    setLoading(true);
    setError('');
    setAnalysis(null);
    try {
      setAnalysis(await analyzeProduct(productId));
    } catch (err) {
      setError(parseApiError(err) || 'Analysis service unavailable. Start the Phase 5 API and try again.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="analysis-page d-flex flex-column gap-3">
      <PageHeader eyebrow="Phase 5 - LangGraph" title="Inventory Analysis" description="Review stock, replenishment, and supplier readiness for one product." />
      <section className="card border-0 shadow-sm analysis-controls">
        <div className="card-body">
          <form onSubmit={runAnalysis} className="row g-3 align-items-end">
            <div className="col-md-8">
              <label htmlFor="analysis-product" className="form-label fw-semibold">Product</label>
              <select id="analysis-product" className="form-select" value={productId} onChange={(event) => setProductId(event.target.value)} disabled={loadingProducts || loading}>
                <option value="">Select a product</option>
                {products.map((product) => <option key={product.id} value={product.id}>{product.sku} - {product.name}</option>)}
              </select>
            </div>
            <div className="col-md-4"><button type="submit" className="btn btn-modern btn-modern-primary w-100" disabled={!productId || loading}>{loading ? 'Running workflow...' : 'Analyze inventory'} <FaArrowRight /></button></div>
          </form>
        </div>
      </section>
      {loading && <LoadingSpinner message="Agents are analyzing inventory..." />}
      {error && <div className="alert alert-danger d-flex gap-2 align-items-center" role="alert"><FaTriangleExclamation />{error}</div>}
      {analysis && (
        <>
          <section className="card border-0 shadow-sm analysis-workflow"><div className="card-body"><div className="d-flex flex-wrap gap-2">
            {steps.map((step, index) => <span key={step} className={`badge ${index === steps.length - 1 && analysis.audit_report ? 'bg-success' : 'bg-primary-subtle text-primary-emphasis'} py-2 px-3`}>{index === steps.length - 1 && analysis.audit_report ? <FaCircleCheck className="me-1" /> : null}{step}</span>)}
          </div></div></section>
          {analysis.errors?.length > 0 && <div className="alert alert-warning"><strong>Analysis notice:</strong> Current inventory and supplier data is shown. AI-generated demand commentary was unavailable.</div>}
          <div className="row g-3">
            <ResultCard title="Product Details" data={productDetails(analysis.product_data)} wide />
            <ResultCard title="Demand Forecast" data={demandDetails(analysis.demand_forecast)} />
            <ResultCard title="Reorder Recommendation" data={reorderDetails(analysis.reorder_recommendation)} />
            <ResultCard title="Supplier Quote" data={supplierDetails(analysis.supplier_quote, analysis.reorder_recommendation)} />
            <div className="col-12"><section className="card border-0 shadow-sm analysis-audit"><div className="card-body"><h3 className="h6">Inventory Audit</h3><p className="mb-0">{analysis.audit_report || 'No audit report returned.'}</p></div></section></div>
          </div>
        </>
      )}
    </div>
  );
}

function ResultCard({ title, data = {}, wide = false }) {
  return <div className={wide ? 'col-12' : 'col-lg-4'}><section className="card border-0 shadow-sm h-100 analysis-result-card"><div className="card-body"><h3 className="h6">{title}</h3><div className={wide ? 'row row-cols-1 row-cols-md-3 g-0' : ''}>{Object.entries(data).map(([key, value]) => <div key={key} className={wide ? 'col d-flex justify-content-between gap-3 border-bottom py-2 px-md-2' : 'd-flex justify-content-between gap-3 border-bottom py-2'}><span className="text-muted text-capitalize">{key.replaceAll('_', ' ')}</span><strong className="text-end">{formatAnalysisValue(value)}</strong></div>)}</div></div></section></div>;
}

function productDetails(product = {}) {
  return {
    sku: product.sku,
    name: product.name,
    category: product.category,
    unit_price: product.unitPrice ?? product.unit_price,
    cost_price: product.costPrice ?? product.cost_price,
    reorder_point: product.reorderPoint ?? product.reorder_point,
    reorder_quantity: product.reorderQuantity ?? product.reorder_quantity,
    quantity_on_hand: product.quantityOnHand ?? product.quantity_on_hand,
    quantity_reserved: product.quantityReserved ?? product.quantity_reserved,
    quantity_available: product.quantityAvailable ?? product.quantity_available,
    supplier_code: product.supplier_code,
    supplier_name: product.supplierName ?? product.supplier_name,
  };
}

function demandDetails(forecast = {}) {
  const details = {};
  if (Number(forecast.avg_daily_demand) > 0) details.average_daily_sales = forecast.avg_daily_demand;
  if (Number(forecast.days_of_stock_remaining) > 0) details.estimated_days_of_stock = forecast.days_of_stock_remaining;
  if (forecast.stockout_risk && forecast.stockout_risk !== 'unknown') details.stockout_assessment = formatRisk(forecast.stockout_risk);
  if (forecast.demand_trend && forecast.demand_trend !== 'unknown') details.demand_trend = formatTrend(forecast.demand_trend);
  return Object.keys(details).length ? details : { demand_history: 'No recent sales history is available for a demand estimate.' };
}

function reorderDetails(recommendation = {}) {
  const details = {
    reorder_needed: recommendation.reorder_required ? 'Yes' : 'No',
    recommendation: recommendation.reason,
  };
  if (recommendation.reorder_required) {
    details.recommended_quantity = recommendation.recommended_quantity;
    details.order_timing = formatUrgency(recommendation.urgency);
  }
  return details;
}

function supplierDetails(quote = {}, recommendation = {}) {
  const details = { supplier_code: quote.supplier_code || 'Not assigned' };
  if (recommendation.reorder_required) {
    details.unit_cost = quote.quoted_unit_cost;
    details.total_order_cost = quote.total_order_cost;
    details.estimated_delivery = `${quote.estimated_lead_time_days} days`;
  }
  return details;
}

function formatUrgency(urgency) {
  return ({ immediate: 'Order immediately', within_3_days: 'Order within 3 days', within_week: 'Order within one week' })[urgency] || 'No order needed';
}

function formatRisk(risk) {
  return ({ high: 'High stockout risk', medium: 'Stock is at the reorder level', low: 'No immediate stockout risk', none: 'No immediate stockout risk' })[risk] || 'Not available';
}

function formatTrend(trend) {
  return ({ increasing: 'Sales are increasing', stable: 'Sales are stable', decreasing: 'Sales are decreasing' })[trend] || 'Not available';
}

function formatAnalysisValue(value) {
  if (value === null || value === undefined || value === '') return 'Not available';
  if (typeof value === 'string' && value.includes('|')) return 'Not available';
  return String(value);
}
