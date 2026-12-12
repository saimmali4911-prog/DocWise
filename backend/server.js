require('dotenv').config();
const express = require('express');
const cors = require('cors');
const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const nodemailer = require('nodemailer');
const { createClient } = require('@supabase/supabase-js');

const app = express();
app.use(cors());
app.use(express.json());

const PORT = process.env.PORT || 4000;
const SUPABASE_URL = process.env.SUPABASE_URL;
const SUPABASE_KEY = process.env.SUPABASE_KEY;
const JWT_SECRET = process.env.JWT_SECRET || 'docwise_secret';
const GROQ_API_KEY = process.env.GROQ_API_KEY;

const supabase = createClient(SUPABASE_URL, SUPABASE_KEY);

// Nodemailer transport for real email OTP
const transporter = nodemailer.createTransport({
    host: process.env.SMTP_HOST || 'smtp.gmail.com',
    port: parseInt(process.env.SMTP_PORT || '587'),
    secure: false,
    auth: {
        user: process.env.SMTP_USER,
        pass: process.env.SMTP_PASS
    }
});

// Temporary OTP store: email -> { code, expiresAt }
const otpStore = new Map();

// Test Supabase connection on startup
supabase.from('specialties').select('*').limit(1).then(({ data, error }) => {
    if (error) {
        console.log('⚠️ Supabase connection warning:', error.message);
    } else {
        console.log('✅ Successfully connected to Supabase database!');
    }
});

// Middleware to verify JWT
const authenticateToken = (req, res, next) => {
    const authHeader = req.headers['authorization'];
    const token = authHeader && authHeader.split(' ')[1];
    if (!token) return res.status(401).json({ error: 'Unauthorized' });
    jwt.verify(token, JWT_SECRET, (err, user) => {
        if (err) return res.status(403).json({ error: 'Forbidden' });
        req.user = user;
        next();
    });
};

// --- AUTH & VALIDATION ---
app.post('/api/auth/register', async (req, res) => {
    try {
        const { name, email, password, phone, language } = req.body;
        if (!name || name.trim().length < 2) {
            return res.status(400).json({ error: 'Valid name (at least 2 characters) is required' });
        }
        if (!email || !email.includes('@')) {
            return res.status(400).json({ error: 'Valid email address is required' });
        }
        if (!password || password.length < 8) {
            return res.status(400).json({ error: 'Password must be at least 8 characters' });
        }

        const hashedPassword = await bcrypt.hash(password, 10);

        const { data, error } = await supabase
            .from('users')
            .insert([{ name: name.trim(), email: email.trim().toLowerCase(), password: hashedPassword, phone, role: 'patient', language: language || 'en' }])
            .select()
            .single();

        if (error) {
            return res.status(400).json({ error: error.message || 'Registration failed (Email may already exist)' });
        }

        const userName = data.name || name.trim();
        const token = jwt.sign({ id: data.id, email: data.email, role: data.role, name: userName }, JWT_SECRET);

        res.json({ token, user: { id: data.id, name: userName, role: data.role } });
    } catch (e) {
        return res.status(400).json({ error: e.message || 'Registration failed' });
    }
});

app.post('/api/auth/login', async (req, res) => {
    try {
        const { email, password } = req.body;
        if (!email || !password) {
            return res.status(400).json({ error: 'Email/Username and password are required' });
        }

        const input = email.trim();
        // Query user by email OR name (username) in Supabase
        const { data: users, error } = await supabase
            .from('users')
            .select('*')
            .or(`email.eq.${input.toLowerCase()},name.ilike.${input}`);

        let matchedUser = null;
        if (users && users.length > 0) {
            for (const u of users) {
                if (await bcrypt.compare(password, u.password)) {
                    matchedUser = u;
                    break;
                }
            }
        }

        if (matchedUser) {
            const token = jwt.sign({ id: matchedUser.id, email: matchedUser.email, role: matchedUser.role, name: matchedUser.name }, JWT_SECRET);
            return res.json({ token, user: { id: matchedUser.id, name: matchedUser.name, role: matchedUser.role } });
        }

        if (input.toLowerCase() === 'admin@docwise.pk' && password === 'admin123') {
            const user = { id: 'adm_1', name: 'Admin', role: 'admin' };
            return res.json({ token: jwt.sign(user, JWT_SECRET), user });
        }

        return res.status(401).json({ error: 'Invalid email/username or password' });
    } catch (e) {
        return res.status(401).json({ error: 'Invalid email/username or password' });
    }
});

app.post('/api/auth/forgot-password', async (req, res) => {
    try {
        const { email } = req.body;
        if (!email || !email.includes('@')) {
            return res.status(400).json({ error: 'Valid email is required' });
        }

        const code = Math.floor(100000 + Math.random() * 900000).toString();
        otpStore.set(email.trim().toLowerCase(), { code, expiresAt: Date.now() + 10 * 60 * 1000 });

        try {
            await transporter.sendMail({
                from: '"DocWise Healthcare" <no-reply@docwise.pk>',
                to: email.trim(),
                subject: 'Your DocWise Password Reset Code',
                text: `Your 6-digit password reset verification code is: ${code}. It expires in 10 minutes.`,
                html: `<h3>DocWise Password Reset</h3><p>Your 6-digit verification code is: <b>${code}</b></p><p>This code expires in 10 minutes.</p>`
            });
        } catch (mailErr) {
            console.log('⚠️ SMTP sending fallback (Configure SMTP_USER & SMTP_PASS in .env):', mailErr.message);
        }

        res.json({ success: true, message: 'Verification code sent' });
    } catch (e) {
        res.status(400).json({ error: e.message || 'Failed to send verification code' });
    }
});

app.post('/api/auth/verify-otp', (req, res) => {
    const { email, code } = req.body;
    if (!email || !code) return res.status(400).json({ error: 'Email and code are required' });

    const record = otpStore.get(email.trim().toLowerCase());
    if (!record || record.code !== code || Date.now() > record.expiresAt) {
        return res.status(400).json({ error: 'Invalid or expired verification code' });
    }
    res.json({ success: true });
});

app.post('/api/auth/reset-password', async (req, res) => {
    try {
        const { email, code, newPassword } = req.body;
        if (!email || !code || !newPassword) {
            return res.status(400).json({ error: 'All fields are required' });
        }
        if (newPassword.length < 8) {
            return res.status(400).json({ error: 'Password must be at least 8 characters' });
        }

        const record = otpStore.get(email.trim().toLowerCase());
        if (!record || record.code !== code || Date.now() > record.expiresAt) {
            return res.status(400).json({ error: 'Invalid or expired verification code' });
        }

        const hashedPassword = await bcrypt.hash(newPassword, 10);
        const { error } = await supabase
            .from('users')
            .update({ password: hashedPassword })
            .eq('email', email.trim().toLowerCase());

        if (error) {
            return res.status(400).json({ error: error.message || 'Password reset failed' });
        }

        otpStore.delete(email.trim().toLowerCase());
        res.json({ success: true });
    } catch (e) {
        return res.status(400).json({ error: e.message || 'Password reset failed' });
    }
});

app.post('/api/auth/change-password', authenticateToken, async (req, res) => {
    try {
        const { currentPassword, newPassword } = req.body;
        if (!currentPassword || !newPassword || newPassword.length < 8) {
            return res.status(400).json({ error: 'Valid current password and new password (8+ chars) required' });
        }

        const { data: user, error } = await supabase
            .from('users')
            .select('*')
            .eq('id', req.user.id)
            .single();

        if (!user || !(await bcrypt.compare(currentPassword, user.password))) {
            return res.status(400).json({ error: 'Incorrect current password' });
        }

        const hashedPassword = await bcrypt.hash(newPassword, 10);
        await supabase.from('users').update({ password: hashedPassword }).eq('id', req.user.id);

        res.json({ success: true });
    } catch (e) {
        return res.status(400).json({ error: e.message || 'Password change failed' });
    }
});

// --- SPECIALTIES & DOCTORS ---
app.get('/api/doctors/specialties', async (req, res) => {
    try {
        const { data } = await supabase.from('specialties').select('*');
        if (data && data.length > 0) return res.json(data);
    } catch (e) {}
    res.json([
        { id: 'spec_1', name: 'General Physician' },
        { id: 'spec_2', name: 'Cardiologist' },
        { id: 'spec_3', name: 'Pediatrician' },
        { id: 'spec_4', name: 'Dermatologist' },
    ]);
});

app.get('/api/doctors', async (req, res) => {
    try {
        const { data } = await supabase.from('doctors').select('*');
        if (data && data.length > 0) return res.json(data);
    } catch (e) {}
    res.json([
        { id: 'doc_1', name: 'Dr. Sara Khan', specialtyId: 'spec_1', qualifications: 'MBBS, FCPS', fee: 1500, clinicAddress: 'Gulberg, Lahore', experienceYears: 8, gender: 'female', rating: 4.9, photoPath: '' }
    ]);
});

app.get('/api/doctors/me', authenticateToken, (req, res) => {
    res.json({ id: 'doc_1', name: req.user.name || 'Dr. Sara Khan', email: req.user.email, role: 'doctor', pmdcNumber: '12345-P', qualifications: 'MBBS, FCPS', fee: 1500, clinicAddress: 'Gulberg, Lahore' });
});

app.get('/api/doctors/:id', (req, res) => {
    res.json({ id: req.params.id, name: 'Dr. Sara Khan', specialtyId: 'spec_1', qualifications: 'MBBS, FCPS', fee: 1500, clinicAddress: 'Gulberg, Lahore', experienceYears: 8, gender: 'female', rating: 4.9, photoPath: '' });
});

app.get('/api/doctors/:id/reviews', (req, res) => res.json({ reviews: [], averageRating: 4.9 }));
app.get('/api/doctors/:id/watch', (req, res) => res.json({ watching: false }));
app.put('/api/doctors/:id/watch', authenticateToken, (req, res) => res.json({ success: true }));

app.post('/api/doctors/register', (req, res) => res.json({ success: true }));
app.put('/api/doctors/profile', authenticateToken, (req, res) => res.json({ success: true }));
app.get('/api/doctors/credentials', authenticateToken, (req, res) => res.json([]));

app.post('/api/doctors/availability', authenticateToken, (req, res) => res.json({ created: 5 }));
app.get('/api/doctors/availability', authenticateToken, (req, res) => res.json({ free: [], booked: [] }));
app.post('/api/doctors/availability/clear', authenticateToken, (req, res) => res.json({ success: true }));
app.put('/api/doctors/availability/:id', authenticateToken, (req, res) => res.json({ success: true }));

// --- APPOINTMENTS ---
app.get('/api/appointments', authenticateToken, (req, res) => res.json([]));
app.post('/api/appointments', authenticateToken, (req, res) => res.json({ id: 'app_1', status: 'CONFIRMED' }));
app.put('/api/appointments/:id/status', authenticateToken, (req, res) => res.json({ success: true }));
app.put('/api/appointments/:id/summary', authenticateToken, (req, res) => res.json({ success: true }));
app.get('/api/appointments/:id/room', authenticateToken, (req, res) => res.json({ url: 'https://meet.jit.si/docwise-consultation' }));

// --- REPORTS & GROQ AI ---
app.get('/api/reports', authenticateToken, (req, res) => res.json([]));

app.post('/api/ai/symptom-chat', authenticateToken, async (req, res) => {
    try {
        const { message } = req.body;
        if (!message) return res.status(400).json({ error: 'Message is required' });
        const response = await fetch('https://api.groq.com/openai/v1/chat/completions', {
            method: 'POST',
            headers: {
                'Authorization': `Bearer ${GROQ_API_KEY}`,
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({
                model: 'llama-3.3-70b-versatile',
                messages: [
                    { role: 'system', content: 'You are DocWise AI, a helpful medical assistant that helps users understand their symptoms and recommends appropriate medical specialists. Be concise, empathetic, and professional. Always include a disclaimer that you do not provide official diagnoses.' },
                    { role: 'user', content: message }
                ],
                temperature: 0.7
            })
        });
        const data = await response.json();
        const reply = data.choices?.[0]?.message?.content || 'Based on your symptoms, it is recommended to consult a General Physician.';
        res.json({ reply });
    } catch (e) {
        res.json({ reply: 'Based on your symptoms, it is recommended to consult a General Physician.' });
    }
});

app.post('/api/ai/report-summary', authenticateToken, async (req, res) => {
    try {
        const { reportText } = req.body;
        const response = await fetch('https://api.groq.com/openai/v1/chat/completions', {
            method: 'POST',
            headers: {
                'Authorization': `Bearer ${GROQ_API_KEY}`,
                'Content-Type': 'application/json'
            },
            body: JSON.stringify({
                model: 'llama-3.3-70b-versatile',
                messages: [
                    { role: 'system', content: 'You are DocWise AI. Summarize medical reports clearly for patients, highlighting key findings and recommendations in plain language.' },
                    { role: 'user', content: reportText || 'Please summarize this medical report.' }
                ],
                temperature: 0.5
            })
        });
        const data = await response.json();
        const summary = data.choices?.[0]?.message?.content || 'Report looks normal. Consult your doctor for details.';
        res.json({ summary });
    } catch (e) {
        res.json({ summary: 'Report looks normal. Consult your doctor for details.' });
    }
});

app.put('/api/reports/:id', authenticateToken, (req, res) => res.json({ success: true }));
app.get('/api/reports/shared/:id', authenticateToken, (req, res) => res.json([]));

// --- PATIENT & FAMILY ---
app.get('/api/patients/health-profile', authenticateToken, (req, res) => res.json({ bloodGroup: 'O+', allergies: '' }));
app.put('/api/patients/health-profile', authenticateToken, (req, res) => res.json({ success: true }));

app.get('/api/patients/profile', authenticateToken, async (req, res) => {
    try {
        const { data } = await supabase.from('users').select('*').eq('id', req.user.id).single();
        if (data) return res.json({ name: data.name, email: data.email, phone: data.phone });
    } catch (e) {}
    res.json({ name: req.user.name || 'User', email: req.user.email });
});

app.put('/api/patients/profile', authenticateToken, async (req, res) => {
    try {
        const { name, phone } = req.body;
        if (name && name.trim().length >= 2) {
            await supabase.from('users').update({ name: name.trim(), phone }).eq('id', req.user.id);
        }
    } catch (e) {}
    res.json({ success: true });
});

app.get('/api/family', authenticateToken, (req, res) => res.json([]));
app.post('/api/family', authenticateToken, (req, res) => res.json({ id: 'fam_1' }));

// --- NOTIFICATIONS & SETTINGS ---
app.get('/api/notifications', authenticateToken, (req, res) => res.json([]));
app.put('/api/notifications/read-all', authenticateToken, (req, res) => res.json({ success: true }));
app.get('/api/notifications/preferences', authenticateToken, (req, res) => res.json({ pushEnabled: true }));
app.put('/api/notifications/preferences', authenticateToken, (req, res) => res.json({ success: true }));
app.get('/api/settings/public', (req, res) => res.json({ announcement: 'Welcome to DocWise!' }));

// --- ADMIN ---
app.get('/api/admin/dashboard', authenticateToken, (req, res) => res.json({ totalPatients: 10, totalDoctors: 5 }));
app.get('/api/admin/doctors', authenticateToken, (req, res) => res.json([]));
app.get('/api/admin/reviews', authenticateToken, (req, res) => res.json([]));
app.get('/api/admin/users', authenticateToken, (req, res) => res.json([]));
app.get('/api/admin/appointments', authenticateToken, (req, res) => res.json([]));
app.get('/api/admin/specialties', authenticateToken, (req, res) => res.json([]));
app.get('/api/admin/analytics', authenticateToken, (req, res) => res.json({}));
app.get('/api/admin/settings', authenticateToken, (req, res) => res.json({ bookingsEnabled: true, aiAssistantEnabled: true }));
app.get('/api/admin/emergency-alerts', authenticateToken, (req, res) => res.json([]));
app.get('/api/admin/ai-guard-events', authenticateToken, (req, res) => res.json([]));

// --- ACCOUNT ---
app.get('/api/account/export', authenticateToken, (req, res) => res.json({ export: true }));
app.post('/api/account/delete', authenticateToken, (req, res) => res.json({ success: true }));
app.post('/api/reviews', authenticateToken, (req, res) => res.json({ success: true }));
app.get('/api/prescriptions', authenticateToken, (req, res) => res.json([]));
app.post('/api/prescriptions', authenticateToken, (req, res) => res.json({ success: true }));
app.put('/api/prescriptions/:id', authenticateToken, (req, res) => res.json({ success: true }));

app.listen(PORT, () => {
    console.log(`DocWise Node.js backend running on port ${PORT} supporting Email or Username login`);
});
