import { useState } from 'react';
import toast from 'react-hot-toast';
import { FaArrowUp, FaBook, FaCircleInfo, FaUser, FaDatabase } from 'react-icons/fa6';
import PageHeader from '../components/PageHeader';
import { askAgentQuestion } from '../services/ragService';
import { parseApiError } from '../utils/apiError';

const SAMPLE_QUESTIONS = [
  // get_low_stock_alerts
  'Which grocery products are below reorder point?',
  // get_product_stock
  'What is the current availability of Basmati Rice?',
  // get_supplier_catalog
  'Who supplies the product USB-C Hub?',
  // get_dashboard_stats
  'What is the total value of our current inventory?',
  // search_inventory_policy
  'What is the reorder point formula?',
  'When does a PO need Store Manager approval?',
];

export default function RagAssistantPage() {
  const [question, setQuestion] = useState('');
  const [loading, setLoading] = useState(false);
  const [messages, setMessages] = useState([]);

  const ask = async (nextQuestion) => {
    const trimmed = nextQuestion.trim();
    if (!trimmed) {
      toast.error('Please enter a question.');
      return;
    }

    const pending = {
      id: Date.now(),
      question: trimmed,
      answer: '',
      fromLiveData: false,
      sourceDocuments: [],
      error: '',
    };

    setMessages((prev) => [...prev, pending]);
    setQuestion('');
    setLoading(true);

    try {
      const result = await askAgentQuestion(trimmed);
      setMessages((prev) =>
        prev.map((item) =>
          item.id === pending.id
            ? {
                ...item,
                answer: result.answer,
                fromLiveData: result.answer.length > 20,
                sourceDocuments: result.sourceDocuments,
              }
            : item
        )
      );
    } catch (error) {
      const message = parseApiError(error);
      setMessages((prev) =>
        prev.map((item) =>
          item.id === pending.id ? { ...item, error: message } : item
        )
      );
      toast.error(message);
    } finally {
      setLoading(false);
    }
  };

  const onSubmit = (event) => {
    event.preventDefault();
    ask(question);
  };

  return (
    <div className="d-flex flex-column gap-3 rag-assistant-shell">
      <PageHeader
        eyebrow="Phase 3 — Inventory Agent"
        title="Inventory Assistant"
        description="Ask any question — live stock levels, reorder alerts, dashboard summaries, or inventory policy."
      />

      <section className="card border-0 rag-composer">
        <div className="card-body">
          <form onSubmit={onSubmit} className="d-flex flex-column gap-2">
            <label htmlFor="rag-question" className="form-label mb-0 fw-semibold">
              Ask about inventory
            </label>
            <div className="rag-input-row">
              <textarea
                id="rag-question"
                value={question}
                onChange={(event) => setQuestion(event.target.value)}
                placeholder="e.g. Which grocery products are below reorder point?"
                className="form-control rag-textarea"
                rows={3}
                disabled={loading}
              />
              <button
                className="btn btn-modern btn-modern-primary rag-send-btn"
                type="submit"
                disabled={loading}
              >
                {loading ? 'Asking...' : 'Ask'} <FaArrowUp />
              </button>
            </div>
          </form>

          <div className="d-flex flex-wrap gap-2 mt-3">
            {SAMPLE_QUESTIONS.map((item) => (
              <button
                type="button"
                className="btn btn-sm btn-outline-primary"
                key={item}
                onClick={() => ask(item)}
                disabled={loading}
              >
                {item}
              </button>
            ))}
          </div>
        </div>
      </section>

      <section className="card border-0 rag-thread">
        <div className="card-body">
          {messages.length === 0 ? (
            <div className="rag-empty-state">
              <FaCircleInfo />
              <p className="mb-0">
                No questions yet. Try asking about low stock products or inventory value.
              </p>
            </div>
          ) : (
            <div className="d-flex flex-column gap-3">
              {messages.map((item) => (
                <article key={item.id} className="rag-message">
                  <div className="rag-bubble rag-user">
                    <div className="rag-bubble-header">
                      <FaUser /> You
                    </div>
                    <p className="mb-0">{item.question}</p>
                  </div>

                  <div className="rag-bubble rag-assistant">
                    <div className="rag-bubble-header">
                      <FaBook /> Assistant
                      {item.fromLiveData && (
                        <span className="ms-2 badge bg-success-subtle text-success-emphasis small">
                          <FaDatabase className="me-1" />live data
                        </span>
                      )}
                    </div>

                    {item.error ? (
                      <p className="mb-0 text-danger">{item.error}</p>
                    ) : (
                      <>
                        <p className="mb-0" style={{ whiteSpace: 'pre-line' }}>
                          {item.answer || 'Working on your answer...'}
                        </p>
                        {item.sourceDocuments?.length > 0 && (
                          <div className="rag-sources mt-2">
                            <div className="small text-muted fw-semibold mb-1">
                              Sources
                            </div>
                            <ol className="mb-0 ps-3">
                              {item.sourceDocuments.map((source, index) => (
                                <li key={`${item.id}-${index}`} className="small">
                                  {source}
                                </li>
                              ))}
                            </ol>
                          </div>
                        )}
                      </>
                    )}
                  </div>
                </article>
              ))}
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
