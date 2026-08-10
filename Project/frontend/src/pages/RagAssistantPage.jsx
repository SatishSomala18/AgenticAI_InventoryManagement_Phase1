import { useState } from 'react';
import toast from 'react-hot-toast';
import { FaArrowUp, FaBook, FaCircleInfo, FaUser } from 'react-icons/fa6';
import PageHeader from '../components/PageHeader';
import { askRagQuestion } from '../services/ragService';
import { parseApiError } from '../utils/apiError';

const sampleQuestions = [
  'What is the reorder point rule?',
  'When does a PO need Store Manager approval?',
  'What are the stock movement types?',
  'How does receiving update stock?',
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
      sourceDocuments: [],
      error: '',
    };

    setMessages((prev) => [...prev, pending]);
    setQuestion('');
    setLoading(true);

    try {
      const result = await askRagQuestion(trimmed);
      setMessages((prev) => prev.map((item) => (
        item.id === pending.id
          ? { ...item, answer: result.answer, sourceDocuments: result.sourceDocuments }
          : item
      )));
    } catch (error) {
      const message = parseApiError(error);
      setMessages((prev) => prev.map((item) => (
        item.id === pending.id
          ? { ...item, error: message, answer: '' }
          : item
      )));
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
        eyebrow="Phase 2"
        title="RAG Inventory Assistant"
        description="Ask policy and operations questions grounded in the inventory manual."
      />

      <section className="card border-0 rag-composer">
        <div className="card-body">
          <form onSubmit={onSubmit} className="d-flex flex-column gap-2">
            <label htmlFor="rag-question" className="form-label mb-0 fw-semibold">Ask a question</label>
            <div className="rag-input-row">
              <textarea
                id="rag-question"
                value={question}
                onChange={(event) => setQuestion(event.target.value)}
                placeholder="Example: What are the stages of a purchase order?"
                className="form-control rag-textarea"
                rows={3}
                disabled={loading}
              />
              <button className="btn btn-modern btn-modern-primary rag-send-btn" type="submit" disabled={loading}>
                {loading ? 'Asking...' : 'Ask'} <FaArrowUp />
              </button>
            </div>
          </form>

          <div className="d-flex flex-wrap gap-2 mt-3">
            {sampleQuestions.map((item) => (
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
              <p className="mb-0">No questions yet. Start with one of the suggested prompts above.</p>
            </div>
          ) : (
            <div className="d-flex flex-column gap-3">
              {messages.map((item) => (
                <article key={item.id} className="rag-message">
                  <div className="rag-bubble rag-user">
                    <div className="rag-bubble-header"><FaUser /> You</div>
                    <p className="mb-0">{item.question}</p>
                  </div>

                  <div className="rag-bubble rag-assistant">
                    <div className="rag-bubble-header"><FaBook /> Assistant</div>
                    {item.error ? (
                      <p className="mb-0 text-danger">{item.error}</p>
                    ) : (
                      <>
                        <p className="mb-2">{item.answer || 'Working on your answer...'}</p>
                        {item.sourceDocuments?.length > 0 ? (
                          <div className="rag-sources">
                            <div className="small text-muted fw-semibold mb-1">Sources</div>
                            <ol className="mb-0 ps-3">
                              {item.sourceDocuments.map((source, index) => (
                                <li key={`${item.id}-${index}`}>{source}</li>
                              ))}
                            </ol>
                          </div>
                        ) : null}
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
