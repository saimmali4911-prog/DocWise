require('dotenv').config();
const { createClient } = require('@supabase/supabase-js');

const supabase = createClient(process.env.SUPABASE_URL, process.env.SUPABASE_KEY);

async function testFire() {
    console.log('🔥 Running test fire on Supabase database...');

    try {
        // 1. Test specialties table
        const { data: specData, error: specError } = await supabase.from('specialties').select('*');
        if (specError) {
            console.log('⚠️ Specialties table check:', specError.message);
        } else {
            console.log('✅ Specialties table operational:', specData.length, 'records found.');
        }

        // 2. Test writing a test user (Test Fire)
        const testEmail = `test_${Date.now()}@docwise.pk`;
        const { data: userData, error: userError } = await supabase
            .from('users')
            .insert([{ name: 'Test User', email: testEmail, password: 'hashedpassword123', role: 'patient' }])
            .select()
            .single();

        if (userError) {
            console.log('⚠️ Users table write test:', userError.message);
            console.log('ℹ️ Note: If tables do not exist yet, please run backend/schema.sql in your Supabase SQL Editor.');
        } else {
            console.log('✅ Users table write test passed! Created test user:', userData.id);

            // Clean up test user
            await supabase.from('users').delete().eq('id', userData.id);
            console.log('🧹 Test user cleaned up successfully.');
        }

    } catch (e) {
        console.error('❌ Test fire error:', e.message);
    }
}

testFire();
