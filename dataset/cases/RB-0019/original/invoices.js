const express = require('express');
const { requireAuth } = require('../middleware/auth');
const invoices = require('../services/invoices');

const router = express.Router();

router.get('/:id', requireAuth, async (req, res) => {
  const invoice = await invoices.findById(req.params.id);
  if (!invoice) {
    return res.status(404).json({ error: 'not found' });
  }
  if (invoice.customerId !== req.user.id) {
    return res.status(403).json({ error: 'forbidden' });
  }
  return res.json(invoice);
});

module.exports = router;
