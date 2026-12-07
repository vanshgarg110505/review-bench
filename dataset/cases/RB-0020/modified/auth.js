const express = require('express');
const passport = require('passport');

const router = express.Router();

router.post('/login', passport.authenticate('local'), (req, res) => {
  const next = req.query.next || '/dashboard';
  res.redirect(next);
});

router.post('/logout', (req, res) => {
  req.logout(() => res.redirect('/'));
});

module.exports = router;
